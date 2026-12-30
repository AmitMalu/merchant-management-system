package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Controller.NixasoftCallbackController;
import com.project2.ism.DTO.PayoutDTO.PayoutCallback;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Repository.PayoutTransactionRepository;
import com.project2.ism.Service.PayoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** When a status answer may move money, and when it must not. */
class NixasoftPayoutStatusServiceTest {

    private final NixasoftClient client = mock(NixasoftClient.class);
    private final PayoutTransactionRepository payouts = mock(PayoutTransactionRepository.class);
    private final PayoutService payoutService = mock(PayoutService.class);
    private final NixasoftPayoutStatusService service =
            new NixasoftPayoutStatusService(client, payouts, payoutService);

    private final PayoutTransaction txn = new PayoutTransaction();

    @BeforeEach
    void setUp() {
        service.setVendorId(7);
        txn.setMerchantRefId("MER100");
        txn.setVendorId(7L);
        txn.setStatus(PayoutTransaction.PayoutStatus.PENDING);
        txn.setAmount(new BigDecimal("1000.00"));
        when(payouts.findByMerchantRefId("MER100")).thenReturn(Optional.of(txn));
    }

    @Test
    void successAndFailureAreApplied() {
        answers(200, "{'status':'SUCCESS','requestId':'MER100','amount':'1000','utr':'U1','orderId':'O1'}");
        service.checkByReference("MER100");

        PayoutCallback success = applied();
        assertEquals("000", success.getTxnStatusCode());
        assertEquals("U1", success.getRrn());
        assertEquals("O1", success.getTxnId());

        clearInvocations(payoutService);
        answers(200, "{'status':'FAILED','requestId':'MER100','amount':'1000.00'}");
        service.checkByReference("MER100");

        assertEquals("001", applied().getTxnStatusCode());
    }

    @Test
    void nothingElseMovesAnything() {
        String[] ignored = {
                "{'status':'PENDING','requestId':'MER100','amount':'1000'}",
                "{'status':'REVERSED','requestId':'MER100','amount':'1000'}",
                "{'status':'FAILED','requestId':'MER999','amount':'1000'}",       // another payout
                "{'status':'FAILED','requestId':'MER100','amount':'10'}",         // another amount
                "{'status':'FAILED','requestId':'MER100'}",                       // no amount
                "{'status':'FAILED','amount':'1000'}",                            // no reference
                "{'statuscode':'ERR','status':'FAILED','requestId':'MER100','amount':'1000'}",
                "{'statuscode':'ERR','message':'Transaction not found'}"};
        for (String answer : ignored) {
            answers(200, answer);
            service.checkByReference("MER100");
        }
        answers(422, "{'status':'FAILED','requestId':'MER100','amount':'1000'}");
        service.checkByReference("MER100");
        when(client.checkStatus(anyLong(), anyString())).thenReturn(NixasoftReply.noAnswer(0, "timeout"));
        service.checkByReference("MER100");

        verifyNoInteractions(payoutService);
    }

    @Test
    void onlyAPendingNixasoftPayoutIsAskedAbout() {
        txn.setVendorId(1L);                                                     // a ViMoPay payout
        service.checkByReference("MER100");
        txn.setVendorId(7L);
        txn.setStatus(PayoutTransaction.PayoutStatus.SUCCESS);
        service.checkByReference("MER100");
        service.checkByReference("MER555");

        verify(client).recordCallback(7L, "MER100");     // the settled payout's callback is only noted in the log
        verifyNoMoreInteractions(client);
        verifyNoInteractions(payoutService);
    }

    @Test
    void theAdminButtonSettlesAFinalAnswer_andSaysWhatWasSaved() {
        when(payouts.findById(1L)).thenReturn(Optional.of(txn));
        doAnswer(i -> {
            txn.setStatus(PayoutTransaction.PayoutStatus.FAILED);
            return null;
        }).when(payoutService).handleCallback(any());
        answers(200, "{'status':'FAILED','requestId':'MER100','amount':'1000'}");

        assertTrue(service.checkNow(1L).contains("back in the wallet"));
        verify(payoutService).handleCallback(any());

        // already settled: nothing is asked or refunded a second time
        assertThrows(IllegalArgumentException.class, () -> service.checkNow(1L));
        verify(client, times(1)).checkStatus(anyLong(), anyString());
    }

    @Test
    void theAdminButtonChangesNothingWithoutAMatchingFinalAnswer() {
        when(payouts.findById(1L)).thenReturn(Optional.of(txn));

        answers(200, "{'status':'PENDING','requestId':'MER100','amount':'1000'}");
        assertTrue(service.checkNow(1L).contains("still pending"));
        answers(200, "{'status':'FAILED','requestId':'MER100','amount':'5'}");
        assertTrue(service.checkNow(1L).contains("does not match"));
        answers(422, "{'statuscode':'ERR','message':'Transaction not found'}");
        assertTrue(service.checkNow(1L).contains("Transaction not found"));

        txn.setVendorId(1L);                                                     // a ViMoPay payout
        assertThrows(IllegalArgumentException.class, () -> service.checkNow(1L));
        assertThrows(IllegalArgumentException.class, () -> service.checkNow(2L));
        verifyNoInteractions(payoutService);
    }

    @Test
    void theCallbackOnlyNamesThePayout_itsOwnStatusIsNotBelieved() {
        NixasoftPayoutStatusService asked = mock(NixasoftPayoutStatusService.class);
        NixasoftCallbackController controller = new NixasoftCallbackController(asked);

        controller.callback(Map.of("requestId", "MER100", "status", "FAILED"), null);
        controller.callback(Map.of("requestId", "1 or 1=1"), null);
        controller.callback(null, Map.of());

        verify(asked, times(1)).checkSoon(any());
        verify(asked).checkSoon("MER100");
    }

    // ----------------------------------------------------------------

    private PayoutCallback applied() {
        ArgumentCaptor<PayoutCallback> callback = ArgumentCaptor.forClass(PayoutCallback.class);
        verify(payoutService).handleCallback(callback.capture());
        return callback.getValue();
    }

    private void answers(int httpStatus, String json) {
        try {
            NixasoftReply reply = NixasoftReply.answered(httpStatus,
                    new ObjectMapper().readTree(json.replace('\'', '"')));
            when(client.checkStatus(anyLong(), anyString())).thenReturn(reply);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
