package com.project2.ism.Service.Chargeback;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Chargeback.*;
import com.project2.ism.Model.InventoryTransactions.ProductSerialNumbers;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.*;
import com.project2.ism.Service.Chargeback.ChargebackCallerResolver.Caller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The rules of a chargeback case, with an in-memory stand-in for the database: who may act, which status moves are
 * allowed, and above all that the money moves exactly once.
 */
class ChargebackServiceTest {

    private static final Long MERCHANT = 5L;
    private static final String REF = "TXN-1001";
    private static final Caller ADMIN = new Caller(1L, "admin@example.com", "Admin One", true, false);

    @TempDir
    Path tmp;

    private final Map<Long, ChargebackCase> store = new LinkedHashMap<>();
    private final List<ChargebackEvent> eventLog = new ArrayList<>();
    private final List<ChargebackAttachment> fileLog = new ArrayList<>();

    private ChargebackCaseRepository cases;
    private ChargebackAttachmentRepository attachments;
    private VendorTransactionsRepository vendorTxns;
    private ProductSerialsRepository serials;
    private MerchantRepository merchants;
    private ChargebackMoneyService money;
    private ChargebackNotificationService notifications;
    private ChargebackService service;

    @BeforeEach
    void setUp() {
        cases = mock(ChargebackCaseRepository.class);
        ChargebackEventRepository events = mock(ChargebackEventRepository.class);
        attachments = mock(ChargebackAttachmentRepository.class);
        vendorTxns = mock(VendorTransactionsRepository.class);
        serials = mock(ProductSerialsRepository.class);
        merchants = mock(MerchantRepository.class);
        money = mock(ChargebackMoneyService.class);
        notifications = mock(ChargebackNotificationService.class);
        ChargebackFileService files = new ChargebackFileService(tmp.toString(), 5 * 1024 * 1024, 5);

        long[] ids = {0};
        when(cases.saveAndFlush(any())).thenAnswer(i -> {
            ChargebackCase c = i.getArgument(0);
            if (c.getId() == null) {
                c.setId(++ids[0]);
            }
            store.put(c.getId(), c);
            return c;
        });
        when(cases.save(any())).thenAnswer(i -> {
            ChargebackCase c = i.getArgument(0);
            store.put(c.getId(), c);
            return c;
        });
        when(cases.findByIdForUpdate(anyLong())).thenAnswer(i -> Optional.ofNullable(store.get(i.<Long>getArgument(0))));
        when(cases.findByActiveTxnKey(anyString())).thenAnswer(i -> store.values().stream()
                .filter(c -> i.getArgument(0).equals(c.getActiveTxnKey())).findFirst());
        when(events.save(any())).thenAnswer(i -> {
            ChargebackEvent e = i.getArgument(0);
            if (e.getId() == null) {
                e.setId((long) eventLog.size() + 1);
                eventLog.add(e);
            }
            return e;
        });
        when(attachments.save(any())).thenAnswer(i -> {
            ChargebackAttachment a = i.getArgument(0);
            a.setId((long) fileLog.size() + 1);
            fileLog.add(a);
            return a;
        });

        VendorTransactions vt = new VendorTransactions();
        vt.setTransactionReferenceId(REF);
        vt.setMid("MID1");
        vt.setTid("TID1");
        vt.setAmount(new BigDecimal("1000.00"));
        vt.setRrn("RRN123");
        vt.setDate(LocalDateTime.now().minusDays(10));
        when(vendorTxns.findByTransactionReferenceId(REF)).thenReturn(Optional.of(vt));

        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT);
        merchant.setBusinessName("Shop One");
        when(merchants.findById(MERCHANT)).thenReturn(Optional.of(merchant));
        ProductSerialNumbers device = new ProductSerialNumbers();
        device.setMerchant(merchant);
        when(serials.findByMidAndTid("MID1", "TID1")).thenReturn(List.of(device));

        when(money.debitForLostCase(any(), any(), any(), any(), any(), any()))
                .thenReturn(new ChargebackMoneyService.DebitResult(77L, new BigDecimal("100.00"), new BigDecimal("-150.00")));

        service = new ChargebackService(cases, events, attachments, vendorTxns, serials, merchants,
                mock(UserRepository.class), mock(EmployeeProfileRepository.class), money, files, notifications,
                "bank@example.com");
    }

    private OpenCaseRequest request(String amount) {
        return new OpenCaseRequest(MERCHANT, REF, new BigDecimal(amount), ChargebackReason.SERVICE_NOT_RECEIVED,
                ChargebackPriority.HIGH, "Some Bank", "BANK-REF-9", LocalDate.now(), LocalDate.now().plusDays(5), "from the bank's email");
    }

    private Long open(String amount) {
        return service.openCase(ADMIN, request(amount), null);
    }

    private static MockMultipartFile pdf(String name) {
        return new MockMultipartFile("files", name, "application/pdf", "%PDF-1.4 test".getBytes());
    }

    private List<ChargebackEventType> eventTypes() {
        return eventLog.stream().map(ChargebackEvent::getEventType).toList();
    }

    // =============================================================================== opening a case

    @Test
    void opening_marksTheLien_numbersTheCase_andMovesItToUnderReview() {
        Long id = service.openCase(ADMIN, request("250.00"), List.of(pdf("notice.pdf")));

        ChargebackCase c = store.get(id);
        assertEquals("CB-000001", c.getCaseNumber());
        assertEquals(ChargebackStatus.UNDER_REVIEW, c.getStatus());
        assertEquals(new BigDecimal("250.00"), c.getLienAmount());
        assertEquals(REF, c.getActiveTxnKey());
        assertEquals("RRN123", c.getRrn());
        verify(money).markLien(MERCHANT, new BigDecimal("250.00"));
        assertEquals(List.of(ChargebackEventType.CASE_RAISED, ChargebackEventType.LIEN_MARKED, ChargebackEventType.NOTE), eventTypes());
        assertTrue(eventLog.get(0).isVisibleToMerchant() && eventLog.get(1).isVisibleToMerchant());
        assertFalse(eventLog.get(2).isVisibleToMerchant(), "the admin's note is internal");
        assertEquals(1, fileLog.size());
        assertEquals(ChargebackFileCategory.BANK_NOTICE, fileLog.get(0).getCategory());
        assertFalse(fileLog.get(0).isVisibleToMerchant(), "the bank's notice stays internal");
        verify(notifications).notifyMerchant(eq(c), anyString(), anyString());
    }

    @Test
    void anAmountAboveTheTransaction_isRefused_andNoMoneyIsHeld() {
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> open("1000.01"));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatus());
        assertTrue(e.getMessage().contains("more than the transaction amount"), e.getMessage());
        verify(money, never()).markLien(any(), any());
        assertTrue(store.isEmpty());
    }

    @Test
    void aMerchantThatDoesNotOwnTheTransaction_isRefused() {
        OpenCaseRequest other = new OpenCaseRequest(99L, REF, new BigDecimal("10"), ChargebackReason.OTHER, null, null, null, null, null, null);
        Merchant stranger = new Merchant();
        stranger.setId(99L);
        when(merchants.findById(99L)).thenReturn(Optional.of(stranger));

        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.openCase(ADMIN, other, null));

        assertTrue(e.getMessage().contains("does not belong"), e.getMessage());
        verify(money, never()).markLien(any(), any());
    }

    @Test
    void aSecondOpenCaseOnTheSameTransaction_isRefused() {
        open("100.00");

        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> open("100.00"));

        assertEquals(HttpStatus.CONFLICT, e.getStatus());
        assertTrue(e.getMessage().contains("CB-000001"), e.getMessage());
        verify(money, times(1)).markLien(any(), any());
    }

    @Test
    void anUnknownTransaction_isNotFound() {
        OpenCaseRequest bad = new OpenCaseRequest(MERCHANT, "NOPE", new BigDecimal("10"), ChargebackReason.OTHER, null, null, null, null, null, null);
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ChargebackApiException.class, () -> service.openCase(ADMIN, bad, null)).getStatus());
    }

    @Test
    void missingFields_areAllReportedTogether() {
        OpenCaseRequest empty = new OpenCaseRequest(null, " ", new BigDecimal("-1"), null, null, null, null, null, null, null);
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.openCase(ADMIN, empty, null));
        assertTrue(e.getFieldMessages().size() >= 4, e.getFieldMessages().toString());
        verifyNoInteractions(money);
    }

    @Test
    void aMerchantWithoutAWallet_cannotHaveAnAmountHeld_andNothingIsKept() {
        doThrow(new IllegalStateException("Merchant wallet not found: 5")).when(money).markLien(any(), any());
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> open("100.00"));
        assertTrue(e.getMessage().contains("no wallet"), e.getMessage());
    }

    @Test
    void aDuplicateKeyFromTheDatabase_meansACaseIsAlreadyOpen_whetherOrNotSpringWrappedTheError() {
        // two admins open the same transaction at the same instant: both pass the check, the unique column stops the second
        var plain = new jakarta.persistence.PersistenceException("duplicate",
                new org.hibernate.exception.ConstraintViolationException("duplicate", new java.sql.SQLException("dup"), "uk_active_txn_key"));
        doThrow(plain).when(cases).saveAndFlush(any());
        ChargebackApiException e1 = assertThrows(ChargebackApiException.class, () -> open("100.00"));
        assertEquals(HttpStatus.CONFLICT, e1.getStatus());

        doThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate")).when(cases).saveAndFlush(any());
        ChargebackApiException e2 = assertThrows(ChargebackApiException.class, () -> open("100.00"));
        assertEquals(HttpStatus.CONFLICT, e2.getStatus());
        verify(money, never()).markLien(any(), any());
    }

    @Test
    void anyOtherDatabaseError_isNotMistakenForADuplicate() {
        doThrow(new IllegalStateException("connection lost")).when(cases).saveAndFlush(any());
        assertThrows(IllegalStateException.class, () -> open("100.00"));
    }

    // =============================================================================== the conversation

    @Test
    void requestingDetails_movesToEvidenceRequired_andTellsTheMerchant() {
        Long id = open("100.00");
        eventLog.clear();

        service.requestDetails(ADMIN, id, new MessageRequest("Send the delivery proof", null), List.of(pdf("sample.pdf")));

        ChargebackCase c = store.get(id);
        assertEquals(ChargebackStatus.EVIDENCE_REQUIRED, c.getStatus());
        assertEquals(ChargebackEventType.DETAILS_REQUESTED, eventLog.get(0).getEventType());
        assertTrue(eventLog.get(0).isVisibleToMerchant());
        assertEquals(ChargebackStatus.UNDER_REVIEW, eventLog.get(0).getFromStatus());
        verify(notifications, atLeastOnce()).notifyMerchant(eq(c), eq("We need details from you"), eq("Send the delivery proof"));
    }

    @Test
    void aMerchantReply_hasToBeOnItsOwnCase_andAnotherMerchantSeesNothing() {
        Long id = open("100.00");
        ChargebackApiException e = assertThrows(ChargebackApiException.class,
                () -> service.merchantReply(999L, id, new MessageRequest("hello", null), null));
        assertEquals(HttpStatus.NOT_FOUND, e.getStatus());
    }

    @Test
    void aMerchantReply_afterTheAdminAsked_putsTheCaseBackWithTheAdmin() {
        Long id = open("100.00");
        service.requestDetails(ADMIN, id, new MessageRequest("Need proof", null), null);
        eventLog.clear();

        service.merchantReply(MERCHANT, id, new MessageRequest("Here is the proof", null), List.of(pdf("proof.pdf")));

        ChargebackCase c = store.get(id);
        assertEquals(ChargebackStatus.UNDER_REVIEW, c.getStatus());
        assertTrue(c.isNeedsAdminAttention());
        assertEquals(ChargebackEventType.MERCHANT_REPLIED, eventLog.get(0).getEventType());
        assertEquals(ChargebackActor.MERCHANT, eventLog.get(0).getActorType());
        ChargebackAttachment proof = fileLog.get(fileLog.size() - 1);
        assertEquals(ChargebackFileCategory.MERCHANT_PROOF, proof.getCategory());
        assertTrue(proof.isVisibleToMerchant());
    }

    @Test
    void anEmptyMerchantReply_isRefused() {
        Long id = open("100.00");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ChargebackApiException.class,
                () -> service.merchantReply(MERCHANT, id, new MessageRequest("  ", null), null)).getStatus());
    }

    @Test
    void aMerchantCannotReplyOnceTheCaseIsDecided() {
        Long id = open("100.00");
        service.resolve(ADMIN, id, new ResolveRequest("WON", null));

        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class,
                () -> service.merchantReply(MERCHANT, id, new MessageRequest("late", null), null)).getStatus());
    }

    @Test
    void anInternalNote_isNotVisibleToTheMerchant_andSendsNoEmail() {
        Long id = open("100.00");
        reset(notifications);

        service.addNote(ADMIN, id, new MessageRequest("call the bank tomorrow", false), null);

        assertFalse(eventLog.get(eventLog.size() - 1).isVisibleToMerchant());
        verifyNoInteractions(notifications);
    }

    @Test
    void aVisibleNote_isSeenByTheMerchant_andTheyAreEmailed() {
        Long id = open("100.00");
        reset(notifications);

        service.addNote(ADMIN, id, new MessageRequest("We have your proof", true), null);

        assertTrue(eventLog.get(eventLog.size() - 1).isVisibleToMerchant());
        verify(notifications).notifyMerchant(any(), anyString(), eq("We have your proof"));
    }

    // =============================================================================== writing to the bank

    @Test
    void sendingToTheBank_recordsTheEmailInternally_andMovesToResponded() {
        Long id = open("100.00");
        eventLog.clear();

        service.sendToBank(ADMIN, id, new SendToBankRequest(List.of("bank@example.com"), null, null,
                "Please find our proof", null), List.of(pdf("our-proof.pdf")));

        assertEquals(ChargebackStatus.RESPONDED, store.get(id).getStatus());
        ChargebackEvent email = eventLog.stream().filter(e -> e.getEventType() == ChargebackEventType.EMAIL_TO_BANK).findFirst().orElseThrow();
        assertFalse(email.isVisibleToMerchant(), "the merchant must not see the email text");
        assertTrue(email.getMessage().contains("Please find our proof"));
        assertTrue(email.getMessage().contains("our-proof.pdf"));
        ChargebackEvent sent = eventLog.stream().filter(e -> e.getEventType() == ChargebackEventType.SENT_TO_BANK).findFirst().orElseThrow();
        assertTrue(sent.isVisibleToMerchant());
        verify(notifications).sendToBank(eq(List.of("bank@example.com")), eq(List.of()), eq("admin@example.com"),
                contains("CB-000001"), eq("Please find our proof"), any(), argThat(m -> m.size() == 1));
    }

    @Test
    void ifTheEmailCannotBeSent_theAdminGetsAnError_soTheChangeIsRolledBack() {
        Long id = open("100.00");
        doThrow(new RuntimeException("The email could not be sent: no route"))
                .when(notifications).sendToBank(any(), any(), any(), any(), any(), any(), any());

        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.sendToBank(ADMIN, id,
                new SendToBankRequest(List.of("bank@example.com"), null, null, "text", null), null));

        assertEquals(HttpStatus.BAD_GATEWAY, e.getStatus());
        assertTrue(e.getMessage().contains("could not be sent"), e.getMessage());
    }

    @Test
    void anInvalidBankAddress_isRefused_beforeAnythingIsSent() {
        Long id = open("100.00");
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.sendToBank(ADMIN, id,
                new SendToBankRequest(List.of("not-an-email"), null, null, "text", null), null));
        assertTrue(e.getMessage().contains("not a valid email"), e.getMessage());
        verify(notifications, never()).sendToBank(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void withNoAddressTyped_theDefaultBankAddressIsUsed() {
        Long id = open("100.00");
        service.sendToBank(ADMIN, id, new SendToBankRequest(null, null, null, "text", null), null);
        verify(notifications).sendToBank(eq(List.of("bank@example.com")), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aFileOfAnotherCase_cannotBeAttachedToTheEmail() {
        Long id = open("100.00");
        when(attachments.findByIdAndCaseId(eq(555L), eq(id))).thenReturn(Optional.empty());
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.sendToBank(ADMIN, id,
                new SendToBankRequest(List.of("bank@example.com"), null, null, "text", List.of(555L)), null));
        assertTrue(e.getMessage().contains("does not belong to this case"), e.getMessage());
    }

    @Test
    void aSubjectCannotInjectExtraMailHeaders() {
        Long id = open("100.00");
        service.sendToBank(ADMIN, id, new SendToBankRequest(List.of("bank@example.com"), null,
                "Case 1\r\nBcc: someone@evil.example", "text", null), null);
        verify(notifications).sendToBank(any(), any(), any(), argThat(s -> !s.contains("\n") && !s.contains("\r")),
                any(), any(), any());
    }

    // =============================================================================== the money decisions

    @Test
    void wonRelease_theLienOnce_andClearsTheOpenKey() {
        Long id = open("250.00");

        service.resolve(ADMIN, id, new ResolveRequest("won", "bank agreed"));

        ChargebackCase c = store.get(id);
        assertEquals(ChargebackStatus.WON, c.getStatus());
        assertEquals(ChargebackResolution.WON, c.getResolution());
        assertEquals(0, c.getLienAmount().signum());
        assertNull(c.getActiveTxnKey(), "a new case may be opened on this transaction later");
        verify(money).releaseLien(MERCHANT, new BigDecimal("250.00"));
        verify(money, never()).debitForLostCase(any(), any(), any(), any(), any(), any());
        assertTrue(eventTypes().containsAll(List.of(ChargebackEventType.WON, ChargebackEventType.LIEN_RELEASED)));
    }

    @Test
    void lostDebitsTheWalletOnce_andReleasesTheLienInTheSameStep() {
        Long id = open("250.00");

        service.resolve(ADMIN, id, new ResolveRequest("LOST", null));

        ChargebackCase c = store.get(id);
        assertEquals(ChargebackStatus.LOST, c.getStatus());
        assertEquals(new BigDecimal("250.00"), c.getDebitedAmount());
        assertEquals(77L, c.getDebitLedgerId());
        assertEquals(0, c.getLienAmount().signum());
        verify(money).debitForLostCase(MERCHANT, new BigDecimal("250.00"), new BigDecimal("250.00"), "CB-000001", REF, "BANK-REF-9");
        verify(money, never()).releaseLien(any(), any());
        ChargebackEvent debited = eventLog.stream().filter(e -> e.getEventType() == ChargebackEventType.WALLET_DEBITED).findFirst().orElseThrow();
        assertTrue(debited.getMessage().contains("negative"), "the merchant is told the wallet went negative: " + debited.getMessage());
    }

    @Test
    void aSecondClick_orASecondAdmin_cannotMoveTheMoneyAgain() {
        Long id = open("250.00");
        service.resolve(ADMIN, id, new ResolveRequest("LOST", null));

        ChargebackApiException again = assertThrows(ChargebackApiException.class,
                () -> service.resolve(ADMIN, id, new ResolveRequest("LOST", null)));
        ChargebackApiException other = assertThrows(ChargebackApiException.class,
                () -> service.resolve(ADMIN, id, new ResolveRequest("WON", null)));

        assertEquals(HttpStatus.CONFLICT, again.getStatus());
        assertEquals(HttpStatus.CONFLICT, other.getStatus());
        verify(money, times(1)).debitForLostCase(any(), any(), any(), any(), any(), any());
        verify(money, never()).releaseLien(any(), any());
    }

    @Test
    void theCaseIsLockedBeforeTheWalletIsTouched() {
        Long id = open("250.00");
        service.resolve(ADMIN, id, new ResolveRequest("WON", null));

        InOrder order = inOrder(cases, money);
        order.verify(cases).findByIdForUpdate(id);
        order.verify(money).releaseLien(any(), any());
    }

    @Test
    void anUnknownOutcome_isRefused_andNothingMoves() {
        Long id = open("250.00");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ChargebackApiException.class,
                () -> service.resolve(ADMIN, id, new ResolveRequest("MAYBE", null))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ChargebackApiException.class,
                () -> service.resolve(ADMIN, id, new ResolveRequest(null, null))).getStatus());
        verify(money, never()).releaseLien(any(), any());
        verify(money, never()).debitForLostCase(any(), any(), any(), any(), any(), any());
    }

    @Test
    void cancelling_releasesTheLien_closesTheCase_andNeedsAReason() {
        Long id = open("250.00");

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ChargebackApiException.class,
                () -> service.cancel(ADMIN, id, new CancelRequest(" "))).getStatus());
        verify(money, never()).releaseLien(any(), any());

        service.cancel(ADMIN, id, new CancelRequest("Opened by mistake"));

        ChargebackCase c = store.get(id);
        assertEquals(ChargebackStatus.CLOSED, c.getStatus());
        assertEquals(ChargebackResolution.CANCELLED, c.getResolution());
        assertNull(c.getActiveTxnKey());
        verify(money, times(1)).releaseLien(MERCHANT, new BigDecimal("250.00"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class,
                () -> service.cancel(ADMIN, id, new CancelRequest("again"))).getStatus());
        verify(money, times(1)).releaseLien(any(), any());
    }

    @Test
    void aDecidedCaseCannotBeCancelled_becauseTheMoneyAlreadyMoved() {
        Long id = open("250.00");
        service.resolve(ADMIN, id, new ResolveRequest("LOST", null));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class,
                () -> service.cancel(ADMIN, id, new CancelRequest("oops"))).getStatus());
        verify(money, never()).releaseLien(any(), any());
    }

    @Test
    void onlyAWonOrLostCaseCanBeClosed() {
        Long id = open("250.00");
        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class, () -> service.close(ADMIN, id)).getStatus());

        service.resolve(ADMIN, id, new ResolveRequest("WON", null));
        service.close(ADMIN, id);

        assertEquals(ChargebackStatus.CLOSED, store.get(id).getStatus());
        assertEquals(ChargebackResolution.WON, store.get(id).getResolution(), "closing keeps the result");
        assertNotNull(store.get(id).getClosedAt());
    }

    @Test
    void aTransactionCanGetANewCase_afterTheFirstOneWasDecided() {
        Long first = open("100.00");
        service.resolve(ADMIN, first, new ResolveRequest("WON", null));

        Long second = open("100.00");

        assertNotEquals(first, second);
        assertEquals("CB-000002", store.get(second).getCaseNumber());
    }

    // =============================================================================== small changes

    @Test
    void aFollowUpDateInThePast_isRefused() {
        Long id = open("100.00");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ChargebackApiException.class, () -> service.updateCase(ADMIN, id,
                new UpdateCaseRequest(null, LocalDate.now().minusDays(1), null, null))).getStatus());
    }

    @Test
    void changingThePriority_isRecordedInternally() {
        Long id = open("100.00");
        eventLog.clear();

        service.updateCase(ADMIN, id, new UpdateCaseRequest(ChargebackPriority.CRITICAL, null, null, null));

        assertEquals(ChargebackPriority.CRITICAL, store.get(id).getPriority());
        assertEquals(ChargebackEventType.CASE_UPDATED, eventLog.get(0).getEventType());
        assertFalse(eventLog.get(0).isVisibleToMerchant());
    }

    @Test
    void nothingCanBeDoneToAClosedCase() {
        Long id = open("100.00");
        service.cancel(ADMIN, id, new CancelRequest("mistake"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class,
                () -> service.addNote(ADMIN, id, new MessageRequest("x", false), null)).getStatus());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ChargebackApiException.class,
                () -> service.requestDetails(ADMIN, id, new MessageRequest("x", false), null)).getStatus());
    }

    @Test
    void aFileThatIsNotReallyAPdf_isRefused() {
        MockMultipartFile fake = new MockMultipartFile("files", "notice.pdf", "application/pdf", "MZ-this-is-an-exe".getBytes());
        ChargebackApiException e = assertThrows(ChargebackApiException.class,
                () -> service.openCase(ADMIN, request("100.00"), List.of(fake)));
        assertTrue(e.getMessage().contains("not a real PDF"), e.getMessage());
    }
}
