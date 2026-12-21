package com.project2.ism.Service.Chargeback;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Chargeback.*;
import com.project2.ism.Model.InventoryTransactions.ProductSerialNumbers;
import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.*;
import com.project2.ism.util.DisputeHold;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** Everything that only READS chargeback cases: the lists, the summary cards, one case, the transaction search, the files. */
@Service
@Transactional(readOnly = true)
public class ChargebackQueryService {

    public record FileDownload(Resource resource, String fileName, String contentType) {
    }

    private static final List<ChargebackStatus> RESOLVED_TAB = List.of(ChargebackStatus.WON, ChargebackStatus.LOST, ChargebackStatus.CLOSED);

    private final ChargebackCaseRepository cases;
    private final ChargebackEventRepository events;
    private final ChargebackAttachmentRepository attachments;
    private final VendorTransactionsRepository vendorTxns;
    private final ProductSerialsRepository serials;
    private final MerchantRepository merchants;
    private final MerchantWalletRepository wallets;
    private final ChargebackFileService files;
    private final int dueSoonDays;

    public ChargebackQueryService(ChargebackCaseRepository cases, ChargebackEventRepository events,
                                  ChargebackAttachmentRepository attachments, VendorTransactionsRepository vendorTxns,
                                  ProductSerialsRepository serials, MerchantRepository merchants,
                                  MerchantWalletRepository wallets, ChargebackFileService files,
                                  @Value("${chargeback.due-soon-days:3}") int dueSoonDays) {
        this.cases = cases;
        this.events = events;
        this.attachments = attachments;
        this.vendorTxns = vendorTxns;
        this.serials = serials;
        this.merchants = merchants;
        this.wallets = wallets;
        this.files = files;
        this.dueSoonDays = dueSoonDays;
    }

    // ------------------------------------------------------------------------------------------ admin

    /** Finds card transactions by the identifiers a bank notice quotes (exact match), with the merchant each belongs to. */
    public List<TransactionRow> searchTransactions(String q) {
        String key = q == null ? "" : q.trim();
        if (key.length() < 4) {
            throw ChargebackApiException.badRequest("Enter at least 4 characters of the transaction reference, RRN or auth code.");
        }
        if (key.length() > 100) {
            throw ChargebackApiException.badRequest("That reference is too long.");
        }
        List<TransactionRow> rows = new ArrayList<>();
        for (VendorTransactions vt : vendorTxns.searchForChargeback(key, PageRequest.of(0, 20))) {
            String open = cases.findByActiveTxnKey(vt.getTransactionReferenceId()).map(ChargebackCase::getCaseNumber).orElse(null);
            Map<Long, String> owners = new LinkedHashMap<>();
            if (vt.getMid() != null && vt.getTid() != null) {
                for (ProductSerialNumbers psn : serials.findByMidAndTid(vt.getMid(), vt.getTid())) {
                    Merchant m = psn.getMerchant();
                    if (m != null) {
                        owners.putIfAbsent(m.getId(), displayName(m));
                    }
                }
            }
            if (owners.isEmpty()) {
                rows.add(row(vt, null, null, open));
            }
            owners.forEach((id, name) -> rows.add(row(vt, id, name, open)));
        }
        return rows;
    }

    public PageResult<CaseRow> list(String tab, String q, ChargebackStatus status, ChargebackPriority priority,
                                    ChargebackReason reason, Long merchantId, int page, int size) {
        Specification<ChargebackCase> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            String t = tab == null ? "all" : tab.trim().toLowerCase(Locale.ROOT);
            switch (t) {
                case "open" -> p.add(root.get("status").in(ChargebackStatus.OPEN));
                case "evidence" -> p.add(cb.equal(root.get("status"), ChargebackStatus.EVIDENCE_REQUIRED));
                case "resolved" -> p.add(root.get("status").in(RESOLVED_TAB));
                default -> { /* all */ }
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (priority != null) {
                p.add(cb.equal(root.get("priority"), priority));
            }
            if (reason != null) {
                p.add(cb.equal(root.get("reason"), reason));
            }
            if (merchantId != null) {
                p.add(cb.equal(root.get("merchantId"), merchantId));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("caseNumber")), like, '\\'),
                        cb.like(cb.lower(root.get("transactionRef")), like, '\\'),
                        cb.like(cb.lower(root.get("bankReference")), like, '\\'),
                        cb.like(cb.lower(root.get("rrn")), like, '\\')));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return page(spec, page, size, false);
    }

    public DashboardSummary summary() {
        LocalDate dueLimit = LocalDate.now().plusDays(dueSoonDays);
        long won = cases.countByResolution(ChargebackResolution.WON);
        long lost = cases.countByResolution(ChargebackResolution.LOST);
        Double winRate = won + lost == 0 ? null
                : BigDecimal.valueOf(won * 100.0 / (won + lost)).setScale(1, RoundingMode.HALF_UP).doubleValue();
        return new DashboardSummary(
                cases.countByStatusIn(ChargebackStatus.OPEN),
                cases.countByStatus(ChargebackStatus.UNDER_REVIEW),
                cases.countByStatus(ChargebackStatus.EVIDENCE_REQUIRED),
                cases.countByStatusInAndFollowUpDateLessThanEqual(ChargebackStatus.OPEN, dueLimit),
                won, lost, cases.sumDisputedExcluding(ChargebackResolution.CANCELLED), winRate);
    }

    public CaseDetail detail(Long caseId, boolean canApprove) {
        ChargebackCase c = cases.findById(caseId).orElseThrow(() -> ChargebackApiException.notFound("Case not found."));
        List<ChargebackAttachment> files = attachments.findByCaseIdOrderByCreatedAtAscIdAsc(caseId);
        List<EventView> eventViews = eventViews(events.findByCaseIdOrderByCreatedAtAscIdAsc(caseId), files);
        MerchantWallet w = wallets.findByMerchantId(c.getMerchantId()).orElse(null);
        WalletView wallet = w == null ? null : new WalletView(
                nz(w.getAvailableBalance()), nz(w.getCutOfAmount()), DisputeHold.of(w), DisputeHold.withdrawable(w));
        String merchant = merchantNames(List.of(c.getMerchantId())).get(c.getMerchantId());
        return new CaseDetail(toRow(c, merchant, false), c.getRrn(), c.getAuthCode(), c.getCardLast4(), c.getCardBrand(),
                c.getTransactionDate(), c.getTransactionAmount(), c.getBankName(), c.getBankReference(),
                c.getOpenedByName(), c.getDebitedAmount(), c.getDebitLedgerId(), c.getResolvedAt(), c.getClosedAt(),
                wallet, allowedActions(c.getStatus(), canApprove), eventViews, attachmentViews(files));
    }

    public FileDownload download(Long caseId, Long attachmentId) {
        ChargebackAttachment a = attachments.findByIdAndCaseId(attachmentId, caseId)
                .orElseThrow(() -> ChargebackApiException.notFound("The file is not available."));
        return new FileDownload(files.load(a.getStoredPath()), a.getOriginalName(), a.getContentType());
    }

    // ------------------------------------------------------------------------------------------ merchant

    public PageResult<CaseRow> merchantList(Long merchantId, String tab, int page, int size) {
        Specification<ChargebackCase> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("merchantId"), merchantId));
            String t = tab == null ? "all" : tab.trim().toLowerCase(Locale.ROOT);
            if (t.equals("open")) {
                p.add(root.get("status").in(ChargebackStatus.OPEN));
            } else if (t.equals("resolved")) {
                p.add(root.get("status").in(RESOLVED_TAB));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return page(spec, page, size, true);
    }

    public MerchantCaseDetail merchantDetail(Long merchantId, Long caseId) {
        ChargebackCase c = cases.findByIdAndMerchantId(caseId, merchantId)
                .orElseThrow(() -> ChargebackApiException.notFound("Case not found."));
        List<ChargebackAttachment> files = attachments.findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc(caseId);
        List<EventView> eventViews = eventViews(events.findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc(caseId), files);
        boolean canReply = c.getStatus() == ChargebackStatus.UNDER_REVIEW || c.getStatus() == ChargebackStatus.EVIDENCE_REQUIRED
                || c.getStatus() == ChargebackStatus.RESPONDED;
        return new MerchantCaseDetail(toRow(c, merchantNames(List.of(merchantId)).get(merchantId), true), c.getRrn(),
                c.getCardLast4(), c.getCardBrand(), c.getTransactionDate(), c.getTransactionAmount(), canReply,
                eventViews, attachmentViews(files));
    }

    public MerchantSummary merchantSummary(Long merchantId) {
        MerchantWallet w = wallets.findByMerchantId(merchantId).orElse(null);
        return new MerchantSummary(
                cases.countByMerchantIdAndStatusIn(merchantId, ChargebackStatus.OPEN),
                cases.countByMerchantIdAndStatus(merchantId, ChargebackStatus.EVIDENCE_REQUIRED),
                cases.countUnseenForMerchant(merchantId),
                DisputeHold.of(w));
    }

    public FileDownload merchantDownload(Long merchantId, Long caseId, Long attachmentId) {
        cases.findByIdAndMerchantId(caseId, merchantId)
                .orElseThrow(() -> ChargebackApiException.notFound("The file is not available."));
        ChargebackAttachment a = attachments.findByIdAndCaseId(attachmentId, caseId)
                .filter(ChargebackAttachment::isVisibleToMerchant)
                .orElseThrow(() -> ChargebackApiException.notFound("The file is not available."));
        return new FileDownload(files.load(a.getStoredPath()), a.getOriginalName(), a.getContentType());
    }

    // ------------------------------------------------------------------------------------------ building the views

    private PageResult<CaseRow> page(Specification<ChargebackCase> spec, int page, int size, boolean forMerchant) {
        int p = Math.max(page, 0);
        int s = Math.min(Math.max(size, 1), 100);
        var result = cases.findAll(spec, PageRequest.of(p, s, Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        Map<Long, String> names = merchantNames(result.getContent().stream().map(ChargebackCase::getMerchantId).distinct().toList());
        List<CaseRow> rows = result.getContent().stream().map(c -> toRow(c, names.get(c.getMerchantId()), forMerchant)).toList();
        return new PageResult<>(rows, result.getTotalElements(), p, s);
    }

    private CaseRow toRow(ChargebackCase c, String merchantName, boolean forMerchant) {
        boolean open = c.getStatus().isOpen();
        boolean dueSoon = open && c.getFollowUpDate() != null
                && !c.getFollowUpDate().isAfter(LocalDate.now().plusDays(dueSoonDays));
        return new CaseRow(c.getId(), c.getCaseNumber(), c.getMerchantId(), merchantName, c.getTransactionRef(),
                c.getDisputedAmount(), c.getReason().name(), c.getReason().label(),
                forMerchant ? null : c.getPriority().name(), c.getStatus().name(), c.getStatus().label(),
                c.getResolution() == null ? null : c.getResolution().name(), c.getBankNoticeDate(),
                forMerchant ? null : c.getFollowUpDate(), !forMerchant && dueSoon, !forMerchant && c.isNeedsAdminAttention(),
                c.getLienAmount(), forMerchant ? null : c.getAssignedToName(), c.getCreatedAt(), c.getUpdatedAt());
    }

    private static TransactionRow row(VendorTransactions vt, Long merchantId, String merchantName, String openCase) {
        return new TransactionRow(vt.getInternalId(), vt.getTransactionReferenceId(), vt.getRrn(), vt.getAuthCode(),
                vt.getDate(), vt.getAmount(), vt.getCardLastFourDigit(), vt.getBrandType(), vt.getStatus(),
                Boolean.TRUE.equals(vt.getSettled()), merchantId, merchantName, openCase);
    }

    private List<EventView> eventViews(List<ChargebackEvent> list, List<ChargebackAttachment> files) {
        Map<Long, List<AttachmentView>> byEvent = attachmentViews(files).stream()
                .filter(a -> a.eventId() != null).collect(Collectors.groupingBy(AttachmentView::eventId));
        return list.stream().map(e -> new EventView(e.getId(), e.getEventType().name(), e.getActorType().name(),
                e.getActorName(), e.getMessage(), e.isVisibleToMerchant(),
                e.getFromStatus() == null ? null : e.getFromStatus().name(),
                e.getToStatus() == null ? null : e.getToStatus().name(), e.getCreatedAt(),
                byEvent.getOrDefault(e.getId(), List.of()))).toList();
    }

    private static List<AttachmentView> attachmentViews(List<ChargebackAttachment> files) {
        return files.stream().map(a -> new AttachmentView(a.getId(), a.getEventId(), a.getCategory().name(),
                a.getOriginalName(), a.getContentType(), a.getSizeBytes(), a.getUploadedByType().name(),
                a.getUploadedByName(), a.isVisibleToMerchant(), a.getCreatedAt())).toList();
    }

    private Map<Long, String> merchantNames(Collection<Long> ids) {
        Map<Long, String> out = new HashMap<>();
        for (Merchant m : merchants.findAllById(ids)) {
            out.put(m.getId(), displayName(m));
        }
        return out;
    }

    private static String displayName(Merchant m) {
        return m.getBusinessName() != null && !m.getBusinessName().isBlank() ? m.getBusinessName() : m.getLegalName();
    }

    /** What the admin screen may offer for a case in this state. The server checks each action again. */
    static List<String> allowedActions(ChargebackStatus s, boolean canApprove) {
        List<String> a = new ArrayList<>();
        switch (s) {
            case RAISED, UNDER_REVIEW, EVIDENCE_REQUIRED, RESPONDED -> {
                a.add("ADD_NOTE");
                a.add("UPDATE");
                a.add("ASSIGN");
                if (s != ChargebackStatus.RAISED) {
                    a.add("REQUEST_DETAILS");
                    a.add("SEND_TO_BANK");
                    a.add("BANK_REPLY");
                    if (canApprove) {
                        a.add("RESOLVE_WON");
                        a.add("RESOLVE_LOST");
                    }
                }
                if (canApprove) {
                    a.add("CANCEL");
                }
            }
            case WON, LOST -> {
                a.add("ADD_NOTE");
                a.add("CLOSE");
            }
            default -> { /* closed: nothing */ }
        }
        return a;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
