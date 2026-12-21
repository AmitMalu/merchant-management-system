package com.project2.ism.Service.Chargeback;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Chargeback.*;
import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.InventoryTransactions.ProductSerialNumbers;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.Users.Permission;
import com.project2.ism.Model.Users.User;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.*;
import com.project2.ism.Service.Chargeback.ChargebackCallerResolver.Caller;
import com.project2.ism.Service.Chargeback.ChargebackFileService.StoredFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Everything that CHANGES a chargeback case. Reading is in {@link ChargebackQueryService}.
 *
 * Rules that hold for every method here:
 * - the case row is locked first, so two admins (or an admin and the merchant) can never act on it at once;
 * - the status only moves along the allowed moves in {@link ChargebackStatus};
 * - money moves only in openCase (lien), resolve (release or debit) and cancel (release), each exactly once, because the
 *   status is checked under the lock;
 * - the merchant is always identified by the caller from the login, never from the request.
 */
@Service
public class ChargebackService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s,;<>]+@[^@\\s,;<>]+\\.[^@\\s,;<>]+$");
    /** Amounts in messages the merchant and the admin read: plain ASCII, so it is safe in every email and log. */
    private static final String RS = "Rs. ";
    private static final long MAX_EMAIL_BYTES = 15L * 1024 * 1024;
    private static final int MAX_RECIPIENTS = 5;

    private final ChargebackCaseRepository cases;
    private final ChargebackEventRepository events;
    private final ChargebackAttachmentRepository attachments;
    private final VendorTransactionsRepository vendorTxns;
    private final ProductSerialsRepository serials;
    private final MerchantRepository merchants;
    private final UserRepository users;
    private final EmployeeProfileRepository profiles;
    private final ChargebackMoneyService money;
    private final ChargebackFileService files;
    private final ChargebackNotificationService notifications;
    private final String defaultBankEmail;

    public ChargebackService(ChargebackCaseRepository cases, ChargebackEventRepository events,
                             ChargebackAttachmentRepository attachments, VendorTransactionsRepository vendorTxns,
                             ProductSerialsRepository serials, MerchantRepository merchants, UserRepository users,
                             EmployeeProfileRepository profiles, ChargebackMoneyService money,
                             ChargebackFileService files, ChargebackNotificationService notifications,
                             @Value("${chargeback.bank-email:}") String defaultBankEmail) {
        this.cases = cases;
        this.events = events;
        this.attachments = attachments;
        this.vendorTxns = vendorTxns;
        this.serials = serials;
        this.merchants = merchants;
        this.users = users;
        this.profiles = profiles;
        this.money = money;
        this.files = files;
        this.notifications = notifications;
        this.defaultBankEmail = defaultBankEmail;
    }

    // =====================================================================================================
    // Admin: open a case from the bank's notice. The lien is marked in the same transaction.
    // =====================================================================================================

    @Transactional
    public Long openCase(Caller caller, OpenCaseRequest req, List<MultipartFile> uploads) {
        List<String> errors = new ArrayList<>();
        if (req == null) {
            throw ChargebackApiException.badRequest("The case details are missing.");
        }
        if (req.merchantId() == null) {
            errors.add("Choose the merchant.");
        }
        String ref = req.transactionRef() == null ? "" : req.transactionRef().trim();
        if (ref.isEmpty()) {
            errors.add("Enter the transaction reference.");
        }
        BigDecimal amount = req.disputedAmount();
        if (amount == null || amount.signum() <= 0) {
            errors.add("Enter the disputed amount (more than zero).");
        } else if (amount.scale() > 2) {
            errors.add("The disputed amount can have at most 2 decimals.");
        }
        if (req.reason() == null) {
            errors.add("Choose the reason.");
        }
        if (tooLong(req.bankName(), 150)) {
            errors.add("The bank name is too long.");
        }
        if (tooLong(req.bankReference(), 100)) {
            errors.add("The bank reference is too long.");
        }
        if (tooLong(req.note(), 2000)) {
            errors.add("The note is too long (2000 characters at most).");
        }
        LocalDate today = LocalDate.now();
        if (req.bankNoticeDate() != null && req.bankNoticeDate().isAfter(today)) {
            errors.add("The bank notice date cannot be in the future.");
        }
        if (req.followUpDate() != null && req.followUpDate().isBefore(today)) {
            errors.add("The follow-up date cannot be in the past.");
        }
        if (!errors.isEmpty()) {
            throw ChargebackApiException.validation(errors);
        }

        VendorTransactions vt = vendorTxns.findByTransactionReferenceId(ref)
                .orElseThrow(() -> ChargebackApiException.notFound("No transaction with the reference \"" + ref + "\"."));
        Merchant merchant = merchants.findById(req.merchantId())
                .orElseThrow(() -> ChargebackApiException.notFound("Merchant not found."));
        if (!belongsTo(vt, merchant.getId())) {
            throw ChargebackApiException.badRequest("This transaction does not belong to the selected merchant.");
        }
        if (vt.getAmount() != null && amount.compareTo(vt.getAmount()) > 0) {
            throw ChargebackApiException.badRequest("The disputed amount (" + RS + amount.toPlainString()
                    + ") is more than the transaction amount (" + RS + vt.getAmount().toPlainString() + ").");
        }
        cases.findByActiveTxnKey(ref).ifPresent(open -> {
            throw ChargebackApiException.conflict("This transaction already has an open chargeback case: "
                    + open.getCaseNumber() + ".");
        });

        LocalDateTime now = LocalDateTime.now();
        ChargebackCase c = new ChargebackCase();
        c.setMerchantId(merchant.getId());
        c.setTransactionRef(ref);
        c.setRrn(vt.getRrn());
        c.setAuthCode(vt.getAuthCode());
        c.setCardLast4(vt.getCardLastFourDigit());
        c.setCardBrand(vt.getBrandType());
        c.setTransactionDate(vt.getDate());
        c.setTransactionAmount(vt.getAmount());
        c.setDisputedAmount(amount);
        c.setReason(req.reason());
        c.setPriority(req.priority() == null ? ChargebackPriority.MEDIUM : req.priority());
        c.setStatus(ChargebackStatus.RAISED);
        c.setBankName(clean(req.bankName()));
        c.setBankReference(clean(req.bankReference()));
        c.setBankNoticeDate(req.bankNoticeDate() == null ? today : req.bankNoticeDate());
        c.setFollowUpDate(req.followUpDate());
        c.setLienAmount(BigDecimal.ZERO);
        c.setOpenedByName(caller.name());
        c.setOpenedByEmail(caller.email());
        c.setActiveTxnKey(ref);
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        try {
            c = cases.saveAndFlush(c);
        } catch (RuntimeException e) {
            // two admins opening the same transaction at the same moment: the unique column lets only one through
            if (isDuplicateKey(e)) {
                throw ChargebackApiException.conflict("This transaction already has an open chargeback case.");
            }
            throw e;
        }
        c.setCaseNumber(String.format("CB-%06d", c.getId()));

        ChargebackEvent raised = addEvent(c, ChargebackEventType.CASE_RAISED, ChargebackActor.ADMIN, caller.name(),
                "A chargeback was raised by the bank on this transaction. Reason: " + req.reason().label()
                        + ". Amount: " + RS + amount.toPlainString() + "."
                        + (c.getBankReference() == null ? "" : " Bank reference: " + c.getBankReference() + "."),
                true, null, ChargebackStatus.RAISED);
        attach(c, raised, uploads, ChargebackFileCategory.BANK_NOTICE, ChargebackActor.ADMIN, caller.name(), false);

        try {
            money.markLien(merchant.getId(), amount);
        } catch (IllegalStateException e) {
            throw ChargebackApiException.badRequest("The merchant has no wallet, so the amount cannot be held.");
        }
        c.setLienAmount(amount);
        ChargebackStatus before = c.getStatus();
        moveTo(c, ChargebackStatus.UNDER_REVIEW);
        addEvent(c, ChargebackEventType.LIEN_MARKED, ChargebackActor.SYSTEM, "System",
                RS + amount.toPlainString() + " is held (lien) on the wallet until the case is decided. "
                        + "The held amount cannot be withdrawn or spent.",
                true, before, c.getStatus());
        if (req.note() != null && !req.note().isBlank()) {
            addEvent(c, ChargebackEventType.NOTE, ChargebackActor.ADMIN, caller.name(), req.note().trim(), false, null, null);
        }
        cases.save(c);

        notifications.notifyMerchant(c, "A chargeback was raised on your transaction",
                "Reason: " + req.reason().label() + "\nAmount: " + RS + amount.toPlainString()
                        + "\n" + RS + amount.toPlainString() + " is held on your wallet until the case is decided.");
        return c.getId();
    }

    // =====================================================================================================
    // Admin: ask the merchant for details, notes, proof, the bank's reply, the email to the bank.
    // =====================================================================================================

    @Transactional
    public void requestDetails(Caller caller, Long caseId, MessageRequest req, List<MultipartFile> uploads) {
        ChargebackCase c = lock(caseId);
        requireWorking(c);
        String text = requireText(req == null ? null : req.message(), "Write what you need from the merchant.");
        ChargebackStatus from = c.getStatus();
        moveTo(c, ChargebackStatus.EVIDENCE_REQUIRED);
        ChargebackEvent ev = addEvent(c, ChargebackEventType.DETAILS_REQUESTED, ChargebackActor.ADMIN, caller.name(),
                text, true, from, c.getStatus());
        attach(c, ev, uploads, ChargebackFileCategory.ADMIN_PROOF, ChargebackActor.ADMIN, caller.name(), true);
        c.setNeedsAdminAttention(false);
        cases.save(c);
        notifications.notifyMerchant(c, "We need details from you", text);
    }

    @Transactional
    public void addNote(Caller caller, Long caseId, MessageRequest req, List<MultipartFile> uploads) {
        ChargebackCase c = lock(caseId);
        if (c.getStatus() == ChargebackStatus.CLOSED) {
            throw ChargebackApiException.conflict("This case is closed.");
        }
        boolean visible = req != null && Boolean.TRUE.equals(req.visibleToMerchant());
        String text = req == null || req.message() == null ? "" : req.message().trim();
        if (text.length() > 4000) {
            throw ChargebackApiException.badRequest("The message is too long (4000 characters at most).");
        }
        boolean hasFiles = hasFiles(uploads);
        if (text.isEmpty() && !hasFiles) {
            throw ChargebackApiException.badRequest("Write a note or attach a file.");
        }
        ChargebackEvent ev = addEvent(c, ChargebackEventType.NOTE, ChargebackActor.ADMIN, caller.name(),
                text.isEmpty() ? "Added a file." : text, visible, null, null);
        attach(c, ev, uploads, ChargebackFileCategory.ADMIN_PROOF, ChargebackActor.ADMIN, caller.name(), visible);
        c.setNeedsAdminAttention(false);
        c.setUpdatedAt(LocalDateTime.now());
        cases.save(c);
        if (visible) {
            notifications.notifyMerchant(c, "There is an update on your case", text);
        }
    }

    @Transactional
    public void recordBankReply(Caller caller, Long caseId, MessageRequest req, List<MultipartFile> uploads) {
        ChargebackCase c = lock(caseId);
        requireWorking(c);
        boolean visible = req != null && Boolean.TRUE.equals(req.visibleToMerchant());
        String text = requireText(req == null ? null : req.message(), "Write what the bank replied.");
        ChargebackEvent ev = addEvent(c, ChargebackEventType.BANK_REPLIED, ChargebackActor.ADMIN, caller.name(),
                text, visible, null, null);
        attach(c, ev, uploads, ChargebackFileCategory.BANK_REPLY, ChargebackActor.ADMIN, caller.name(), visible);
        c.setNeedsAdminAttention(false);
        c.setUpdatedAt(LocalDateTime.now());
        cases.save(c);
    }

    @Transactional
    public void sendToBank(Caller caller, Long caseId, SendToBankRequest req, List<MultipartFile> uploads) {
        ChargebackCase c = lock(caseId);
        requireWorking(c);
        if (req == null) {
            throw ChargebackApiException.badRequest("The email details are missing.");
        }
        List<String> to = cleanEmails(req.to());
        if (to.isEmpty()) {
            to = cleanEmails(Arrays.asList(defaultBankEmail == null ? new String[0] : defaultBankEmail.split("[,;]")));
        }
        if (to.isEmpty()) {
            throw ChargebackApiException.badRequest("Enter the bank's email address.");
        }
        List<String> cc = cleanEmails(req.cc());
        String text = requireText(req.message(), "Write the message for the bank.");
        if (text.length() > 5000) {
            throw ChargebackApiException.badRequest("The message is too long (5000 characters at most).");
        }
        String subject = req.subject() == null || req.subject().isBlank()
                ? "Chargeback " + c.getCaseNumber() + (c.getBankReference() == null ? "" : " - Ref " + c.getBankReference())
                : req.subject().replaceAll("[\\r\\n]+", " ").trim();
        if (subject.length() > 200) {
            subject = subject.substring(0, 200);
        }

        // the files that go with the email: existing ones of THIS case, and new ones added now
        List<ChargebackAttachment> toSend = new ArrayList<>();
        if (req.attachmentIds() != null) {
            for (Long id : new LinkedHashSet<>(req.attachmentIds())) {
                toSend.add(attachments.findByIdAndCaseId(id, c.getId())
                        .orElseThrow(() -> ChargebackApiException.badRequest("File " + id + " does not belong to this case.")));
            }
        }
        ChargebackStatus from = c.getStatus();

        ChargebackEvent emailEvent = addEvent(c, ChargebackEventType.EMAIL_TO_BANK, ChargebackActor.ADMIN, caller.name(),
                "To: " + String.join(", ", to) + (cc.isEmpty() ? "" : "\nCc: " + String.join(", ", cc))
                        + "\nSubject: " + subject + "\n\n" + text, false, null, null);
        toSend.addAll(attach(c, emailEvent, uploads, ChargebackFileCategory.ADMIN_PROOF, ChargebackActor.ADMIN,
                caller.name(), false));

        Map<String, Path> mailFiles = new LinkedHashMap<>();
        long total = 0;
        for (ChargebackAttachment a : toSend) {
            Path p = files.resolve(a.getStoredPath());
            total += a.getSizeBytes();
            String name = a.getOriginalName();
            int n = 2;
            while (mailFiles.containsKey(name)) {
                name = n++ + "_" + a.getOriginalName();
            }
            mailFiles.put(name, p);
        }
        if (total > MAX_EMAIL_BYTES) {
            throw ChargebackApiException.badRequest("The files are too large to send in one email (15 MB in total).");
        }
        if (!toSend.isEmpty()) {
            emailEvent.setMessage(emailEvent.getMessage() + "\n\nAttachments: " + String.join(", ", mailFiles.keySet()));
            events.save(emailEvent);
        }

        moveTo(c, ChargebackStatus.RESPONDED);
        addEvent(c, ChargebackEventType.SENT_TO_BANK, ChargebackActor.ADMIN, caller.name(),
                "The details and proof were sent to the bank.", true, from, c.getStatus());
        c.setNeedsAdminAttention(false);
        cases.saveAndFlush(c);

        try {
            notifications.sendToBank(to, cc, caller.email(), subject, text, c, mailFiles);
        } catch (RuntimeException e) {
            // the whole change (and the files stored in it) is rolled back: "sent" is never recorded for a mail that failed
            throw new ChargebackApiException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
    }

    @Transactional
    public void updateCase(Caller caller, Long caseId, UpdateCaseRequest req) {
        ChargebackCase c = lock(caseId);
        if (c.getStatus() == ChargebackStatus.CLOSED) {
            throw ChargebackApiException.conflict("This case is closed.");
        }
        if (req == null) {
            throw ChargebackApiException.badRequest("Nothing to change.");
        }
        if (tooLong(req.bankName(), 150) || tooLong(req.bankReference(), 100)) {
            throw ChargebackApiException.badRequest("The bank name or reference is too long.");
        }
        if (req.followUpDate() != null && req.followUpDate().isBefore(LocalDate.now())) {
            throw ChargebackApiException.badRequest("The follow-up date cannot be in the past.");
        }
        List<String> changes = new ArrayList<>();
        if (req.priority() != null && req.priority() != c.getPriority()) {
            changes.add("Priority " + c.getPriority() + " -> " + req.priority());
            c.setPriority(req.priority());
        }
        if (req.followUpDate() != null && !req.followUpDate().equals(c.getFollowUpDate())) {
            changes.add("Follow-up date " + (c.getFollowUpDate() == null ? "none" : c.getFollowUpDate()) + " -> " + req.followUpDate());
            c.setFollowUpDate(req.followUpDate());
        }
        if (req.bankName() != null && !Objects.equals(clean(req.bankName()), c.getBankName())) {
            changes.add("Bank name -> " + req.bankName().trim());
            c.setBankName(clean(req.bankName()));
        }
        if (req.bankReference() != null && !Objects.equals(clean(req.bankReference()), c.getBankReference())) {
            changes.add("Bank reference -> " + req.bankReference().trim());
            c.setBankReference(clean(req.bankReference()));
        }
        if (changes.isEmpty()) {
            return;
        }
        addEvent(c, ChargebackEventType.CASE_UPDATED, ChargebackActor.ADMIN, caller.name(), String.join("; ", changes),
                false, null, null);
        c.setUpdatedAt(LocalDateTime.now());
        cases.save(c);
    }

    @Transactional
    public void assign(Caller caller, Long caseId, Long userId) {
        ChargebackCase c = lock(caseId);
        if (c.getStatus() == ChargebackStatus.CLOSED) {
            throw ChargebackApiException.conflict("This case is closed.");
        }
        if (userId == null) {
            c.setAssignedToUserId(null);
            c.setAssignedToName(null);
            addEvent(c, ChargebackEventType.CASE_UPDATED, ChargebackActor.ADMIN, caller.name(), "Assignment removed.",
                    false, null, null);
        } else {
            User target = users.findById(userId)
                    .orElseThrow(() -> ChargebackApiException.badRequest("That user does not exist."));
            boolean admin = "ADMIN".equals(target.getRole()) || "SUPER_ADMIN".equals(target.getRole());
            boolean allowed = "SUPER_ADMIN".equals(target.getRole()) || target.getPermissions().stream()
                    .map(Permission::getName)
                    .anyMatch(n -> n != null && ChargebackCallerResolver.MANAGE_PERMISSION.equalsIgnoreCase(n.trim()));
            if (!admin || !allowed) {
                throw ChargebackApiException.badRequest("That user cannot handle chargeback cases.");
            }
            String name = profiles.findByUserId(userId).map(EmployeeProfile::getFullName)
                    .filter(n -> n != null && !n.isBlank()).orElse(target.getEmail());
            c.setAssignedToUserId(userId);
            c.setAssignedToName(name);
            addEvent(c, ChargebackEventType.CASE_UPDATED, ChargebackActor.ADMIN, caller.name(), "Assigned to " + name + ".",
                    false, null, null);
        }
        c.setUpdatedAt(LocalDateTime.now());
        cases.save(c);
    }

    // =====================================================================================================
    // Admin (approver): the money decisions. Each runs once: the status is checked under the case lock.
    // =====================================================================================================

    @Transactional
    public void resolve(Caller approver, Long caseId, ResolveRequest req) {
        if (req == null || req.outcome() == null) {
            throw ChargebackApiException.badRequest("Choose WON or LOST.");
        }
        ChargebackStatus result;
        switch (req.outcome().trim().toUpperCase(Locale.ROOT)) {
            case "WON" -> result = ChargebackStatus.WON;
            case "LOST" -> result = ChargebackStatus.LOST;
            default -> throw ChargebackApiException.badRequest("The result must be WON or LOST.");
        }
        ChargebackCase c = lock(caseId);
        if (!c.getStatus().isOpen() || c.getStatus() == ChargebackStatus.RAISED) {
            throw ChargebackApiException.conflict("This case is already " + c.getStatus().label().toLowerCase(Locale.ROOT)
                    + ", so it cannot be decided again.");
        }
        String note = req.message() == null ? "" : req.message().trim();
        if (note.length() > 2000) {
            throw ChargebackApiException.badRequest("The message is too long (2000 characters at most).");
        }
        LocalDateTime now = LocalDateTime.now();
        ChargebackStatus from = c.getStatus();
        BigDecimal lien = c.getLienAmount();

        if (result == ChargebackStatus.WON) {
            money.releaseLien(c.getMerchantId(), lien);
            c.setLienAmount(BigDecimal.ZERO);
            moveTo(c, ChargebackStatus.WON);
            c.setResolution(ChargebackResolution.WON);
            addEvent(c, ChargebackEventType.WON, ChargebackActor.ADMIN, approver.name(),
                    "The bank settled the case in your favour." + (note.isEmpty() ? "" : " " + note), true, from, c.getStatus());
            addEvent(c, ChargebackEventType.LIEN_RELEASED, ChargebackActor.SYSTEM, "System",
                    RS + lien.toPlainString() + " is released. It is free to use again.", true, null, null);
        } else {
            ChargebackMoneyService.DebitResult d = money.debitForLostCase(c.getMerchantId(), lien, c.getDisputedAmount(),
                    c.getCaseNumber(), c.getTransactionRef(), c.getBankReference());
            c.setLienAmount(BigDecimal.ZERO);
            c.setDebitedAmount(c.getDisputedAmount());
            c.setDebitLedgerId(d.ledgerId());
            moveTo(c, ChargebackStatus.LOST);
            c.setResolution(ChargebackResolution.LOST);
            addEvent(c, ChargebackEventType.LOST, ChargebackActor.ADMIN, approver.name(),
                    "The bank rejected the dispute, so the chargeback stands." + (note.isEmpty() ? "" : " " + note),
                    true, from, c.getStatus());
            addEvent(c, ChargebackEventType.WALLET_DEBITED, ChargebackActor.SYSTEM, "System",
                    RS + c.getDisputedAmount().toPlainString() + " was debited from your wallet. Balance after: "
                            + RS + d.balanceAfter().toPlainString()
                            + (d.balanceAfter().signum() < 0 ? " (negative: it will be recovered from your next credits)" : "")
                            + ".", true, null, null);
            addEvent(c, ChargebackEventType.LIEN_RELEASED, ChargebackActor.SYSTEM, "System",
                    "The hold of " + RS + lien.toPlainString() + " is released (the amount was debited instead).", true, null, null);
        }
        c.setActiveTxnKey(null);          // no longer "open": a new case may be raised on this transaction
        c.setResolvedAt(now);
        c.setNeedsAdminAttention(false);
        c.setUpdatedAt(now);
        cases.save(c);

        notifications.notifyMerchant(c,
                result == ChargebackStatus.WON ? "Your chargeback case was decided in your favour"
                        : "Your chargeback case was lost",
                result == ChargebackStatus.WON
                        ? "The held amount of " + RS + lien.toPlainString() + " is released."
                        : RS + c.getDisputedAmount().toPlainString() + " was debited from your wallet.");
    }

    @Transactional
    public void cancel(Caller approver, Long caseId, CancelRequest req) {
        ChargebackCase c = lock(caseId);
        if (!c.getStatus().isOpen()) {
            throw ChargebackApiException.conflict("Only a case that is still open can be cancelled.");
        }
        String reason = requireText(req == null ? null : req.reason(), "Write why the case is cancelled.");
        if (reason.length() > 2000) {
            throw ChargebackApiException.badRequest("The reason is too long (2000 characters at most).");
        }
        LocalDateTime now = LocalDateTime.now();
        ChargebackStatus from = c.getStatus();
        BigDecimal lien = c.getLienAmount();
        money.releaseLien(c.getMerchantId(), lien);
        c.setLienAmount(BigDecimal.ZERO);
        moveTo(c, ChargebackStatus.CLOSED);
        c.setResolution(ChargebackResolution.CANCELLED);
        c.setActiveTxnKey(null);
        c.setResolvedAt(now);
        c.setClosedAt(now);
        c.setNeedsAdminAttention(false);
        addEvent(c, ChargebackEventType.CANCELLED, ChargebackActor.ADMIN, approver.name(),
                "This case was cancelled. Reason: " + reason, true, from, c.getStatus());
        addEvent(c, ChargebackEventType.LIEN_RELEASED, ChargebackActor.SYSTEM, "System",
                RS + lien.toPlainString() + " is released. It is free to use again.", true, null, null);
        cases.save(c);
        notifications.notifyMerchant(c, "Your chargeback case was cancelled",
                "Reason: " + reason + "\nThe held amount of " + RS + lien.toPlainString() + " is released.");
    }

    @Transactional
    public void close(Caller caller, Long caseId) {
        ChargebackCase c = lock(caseId);
        if (c.getStatus() != ChargebackStatus.WON && c.getStatus() != ChargebackStatus.LOST) {
            throw ChargebackApiException.conflict("Only a won or lost case can be closed.");
        }
        ChargebackStatus from = c.getStatus();
        moveTo(c, ChargebackStatus.CLOSED);
        c.setClosedAt(LocalDateTime.now());
        addEvent(c, ChargebackEventType.CLOSED, ChargebackActor.ADMIN, caller.name(), "The case is closed.", true, from,
                c.getStatus());
        cases.save(c);
    }

    // =====================================================================================================
    // Merchant: reply to a case. The merchant is the one in the login, and sees only its own cases.
    // =====================================================================================================

    @Transactional
    public void merchantReply(Long merchantId, Long caseId, MessageRequest req, List<MultipartFile> uploads) {
        ChargebackCase c = lock(caseId);
        if (!Objects.equals(c.getMerchantId(), merchantId)) {
            throw ChargebackApiException.notFound("Case not found.");     // same answer as a missing case
        }
        if (c.getStatus() != ChargebackStatus.UNDER_REVIEW && c.getStatus() != ChargebackStatus.EVIDENCE_REQUIRED
                && c.getStatus() != ChargebackStatus.RESPONDED) {
            throw ChargebackApiException.conflict("This case is no longer open for replies.");
        }
        String text = req == null || req.message() == null ? "" : req.message().trim();
        if (text.length() > 4000) {
            throw ChargebackApiException.badRequest("The message is too long (4000 characters at most).");
        }
        if (text.isEmpty() && !hasFiles(uploads)) {
            throw ChargebackApiException.badRequest("Write your reply or attach a file.");
        }
        String name = merchantName(merchantId);
        ChargebackStatus from = c.getStatus();
        if (from == ChargebackStatus.EVIDENCE_REQUIRED) {
            moveTo(c, ChargebackStatus.UNDER_REVIEW);         // the ball is back with the admin
        }
        ChargebackEvent ev = addEvent(c, ChargebackEventType.MERCHANT_REPLIED, ChargebackActor.MERCHANT, name,
                text.isEmpty() ? "Added a file." : text, true, from == c.getStatus() ? null : from,
                from == c.getStatus() ? null : c.getStatus());
        attach(c, ev, uploads, ChargebackFileCategory.MERCHANT_PROOF, ChargebackActor.MERCHANT, name, true);
        c.setNeedsAdminAttention(true);
        c.setMerchantLastSeenAt(LocalDateTime.now());
        c.setUpdatedAt(LocalDateTime.now());
        cases.save(c);
    }

    /** The merchant opened the case: updates the "new update" marker. Changes nothing else. */
    @Transactional
    public void merchantSeen(Long merchantId, Long caseId) {
        ChargebackCase c = cases.findByIdAndMerchantId(caseId, merchantId)
                .orElseThrow(() -> ChargebackApiException.notFound("Case not found."));
        c.setMerchantLastSeenAt(LocalDateTime.now());
        cases.save(c);
    }

    // =====================================================================================================
    // helpers
    // =====================================================================================================

    /** A unique-key violation, whether Spring has translated it (DataIntegrityViolationException) or not. */
    private static boolean isDuplicateKey(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof DataIntegrityViolationException || t instanceof org.hibernate.exception.ConstraintViolationException
                    || t instanceof java.sql.SQLIntegrityConstraintViolationException) {
                return true;
            }
        }
        return false;
    }

    private ChargebackCase lock(Long id) {
        return cases.findByIdForUpdate(id).orElseThrow(() -> ChargebackApiException.notFound("Case not found."));
    }

    /** A case the admin can still work on: not decided and not closed (and past the first moment of RAISED). */
    private static void requireWorking(ChargebackCase c) {
        ChargebackStatus s = c.getStatus();
        if (s != ChargebackStatus.UNDER_REVIEW && s != ChargebackStatus.EVIDENCE_REQUIRED && s != ChargebackStatus.RESPONDED) {
            throw ChargebackApiException.conflict("This case is " + s.label().toLowerCase(Locale.ROOT)
                    + ", so this action is not available.");
        }
    }

    private static void moveTo(ChargebackCase c, ChargebackStatus to) {
        if (c.getStatus() != to) {
            if (!c.getStatus().canMoveTo(to)) {
                throw ChargebackApiException.conflict("A case that is " + c.getStatus().label().toLowerCase(Locale.ROOT)
                        + " cannot move to " + to.label().toLowerCase(Locale.ROOT) + ".");
            }
            c.setStatus(to);
        }
        c.setUpdatedAt(LocalDateTime.now());
    }

    private ChargebackEvent addEvent(ChargebackCase c, ChargebackEventType type, ChargebackActor actor, String actorName,
                                     String message, boolean visibleToMerchant, ChargebackStatus from, ChargebackStatus to) {
        ChargebackEvent e = new ChargebackEvent();
        e.setCaseId(c.getId());
        e.setEventType(type);
        e.setActorType(actor);
        e.setActorName(actorName);
        e.setMessage(message != null && message.length() > 4000 ? message.substring(0, 4000) : message);
        e.setVisibleToMerchant(visibleToMerchant);
        e.setFromStatus(from);
        e.setToStatus(to);
        e.setCreatedAt(LocalDateTime.now());
        return events.save(e);
    }

    private List<ChargebackAttachment> attach(ChargebackCase c, ChargebackEvent event, List<MultipartFile> uploads,
                                              ChargebackFileCategory category, ChargebackActor actor, String actorName,
                                              boolean visible) {
        List<ChargebackAttachment> saved = new ArrayList<>();
        for (StoredFile f : files.storeAll(c.getId(), uploads)) {
            ChargebackAttachment a = new ChargebackAttachment();
            a.setCaseId(c.getId());
            a.setEventId(event == null ? null : event.getId());
            a.setCategory(category);
            a.setOriginalName(f.originalName());
            a.setStoredPath(f.storedPath());
            a.setContentType(f.contentType());
            a.setSizeBytes(f.sizeBytes());
            a.setUploadedByType(actor);
            a.setUploadedByName(actorName);
            a.setVisibleToMerchant(visible);
            a.setCreatedAt(LocalDateTime.now());
            saved.add(attachments.save(a));
        }
        return saved;
    }

    /** True when the device the transaction was made on is (or was) given to this merchant. */
    private boolean belongsTo(VendorTransactions vt, Long merchantId) {
        if (vt.getMid() == null || vt.getTid() == null) {
            return false;
        }
        for (ProductSerialNumbers psn : serials.findByMidAndTid(vt.getMid(), vt.getTid())) {
            if (psn.getMerchant() != null && Objects.equals(psn.getMerchant().getId(), merchantId)) {
                return true;
            }
        }
        return false;
    }

    private String merchantName(Long merchantId) {
        return merchants.findById(merchantId)
                .map(m -> m.getBusinessName() != null && !m.getBusinessName().isBlank() ? m.getBusinessName() : m.getLegalName())
                .orElse("Merchant");
    }

    private static boolean hasFiles(List<MultipartFile> uploads) {
        return uploads != null && uploads.stream().anyMatch(f -> f != null && !f.isEmpty());
    }

    private static String requireText(String text, String message) {
        if (text == null || text.isBlank()) {
            throw ChargebackApiException.badRequest(message);
        }
        return text.trim();
    }

    private static boolean tooLong(String s, int max) {
        return s != null && s.trim().length() > max;
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static List<String> cleanEmails(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (String r : raw) {
            if (r == null || r.isBlank()) {
                continue;
            }
            String e = r.trim();
            if (!EMAIL.matcher(e).matches()) {
                throw ChargebackApiException.badRequest("\"" + e + "\" is not a valid email address.");
            }
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        if (out.size() > MAX_RECIPIENTS) {
            throw ChargebackApiException.badRequest("Use at most " + MAX_RECIPIENTS + " email addresses.");
        }
        return out;
    }
}
