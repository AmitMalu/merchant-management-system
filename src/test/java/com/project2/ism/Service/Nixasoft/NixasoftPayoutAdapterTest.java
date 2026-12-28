package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.DTO.PayoutDTO.PayoutRequest;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import com.project2.ism.Service.PayoutVendorAdapter.AttemptResult;
import com.project2.ism.Service.PayoutVendorAdapter.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** What is sent to Nixasoft, and what each kind of answer means for the money. */
class NixasoftPayoutAdapterTest {

    private final NixasoftClient client = mock(NixasoftClient.class);
    private final VendorBeneficiaryRepository beneficiaries = mock(VendorBeneficiaryRepository.class);
    private final PayoutBankRepository banks = mock(PayoutBankRepository.class);
    private final NixasoftPayoutAdapter adapter = new NixasoftPayoutAdapter(client, beneficiaries, banks);

    @BeforeEach
    void setUp() {
        adapter.setVendorId(7);
        VendorBeneficiary beneficiary = new VendorBeneficiary();
        beneficiary.setPayoutBankId(5L);
        beneficiary.setBeneCode("UTB5");
        beneficiary.setEmail("asha@example.test");
        beneficiary.setMobileNumber("9876543210");
        when(beneficiaries.findForAccount(7L, VendorBeneficiary.Status.ACTIVE, "MERCHANT", 1L, "1234567890",
                "HDFC0000001")).thenReturn(List.of(beneficiary));
        when(banks.findById(5L)).thenReturn(Optional.of(new PayoutBanks("MERCHANT", 1L, "Mrs. ASHA  RAO",
                "HDFC Bank", "HDFC0000001", "Maharashtra", "1234567890")));
    }

    @Test
    void thePayoutCarriesWhatWasRegisteredAndOurReference() {
        answers(200, "{'statuscode':'TXP','data':{'status':'PENDING','apiTxnId':'N1','charge':'5.00'}}");

        AttemptResult result = adapter.submit(7L, request(), BigDecimal.TEN);

        ArgumentCaptor<NixasoftClient.Payout> sent = ArgumentCaptor.forClass(NixasoftClient.Payout.class);
        verify(client).initiatePayout(anyLong(), sent.capture());
        assertEquals("UTB5", sent.getValue().beneCode());
        assertEquals("MER100", sent.getValue().requestId());
        assertEquals("ASHA RAO", sent.getValue().beneficiaryName());
        assertEquals("9876543210", sent.getValue().mobileNumber(), "the holder's, not the merchant's");
        assertEquals("asha@example.test", sent.getValue().emailId());
        assertEquals("IMPS", sent.getValue().transferMode());
        assertEquals(Outcome.PENDING, result.outcome());
        assertEquals("N1", result.vendorTxnId());
        assertEquals(new BigDecimal("5.00"), result.vendorCharges());
    }

    @Test
    void aFinalAnswerAtOnceIsTaken() {
        answers(200, "{'statuscode':'TXP','data':{'status':'SUCCESS','utr':'U1'}}");
        assertEquals(Outcome.SUCCESS, submit().outcome());

        answers(200, "{'statuscode':'TXP','data':{'status':'FAILED'}}");
        assertEquals(Outcome.FAILED, submit().outcome());
    }

    @Test
    void aDocumentedRefusalFails_withoutShowingTheirWords() {
        for (int http : new int[]{400, 401, 403, 422}) {
            answers(http, "{'statuscode':'ERR','message':'Insufficient available balance'}");

            AttemptResult result = submit();

            assertEquals(Outcome.FAILED, result.outcome(), "HTTP " + http);
            assertFalse(result.message().contains("balance"), "our own account is not the merchant's business");
        }
    }

    @Test
    void whenInDoubtTheMoneyStaysHeld() {
        answers(422, "{'statuscode':'ERR','message':'Duplicate requestId'}");
        assertEquals(Outcome.UNKNOWN, submit().outcome());

        answers(500, "{'statuscode':'ERR','message':'internal processing failure'}");
        assertEquals(Outcome.UNKNOWN, submit().outcome());

        answers(503, "{}");
        assertEquals(Outcome.UNKNOWN, submit().outcome());

        answers(200, "{'statuscode':'ERR','message':'something'}");
        assertEquals(Outcome.UNKNOWN, submit().outcome());

        answers(200, "{'hello':'world'}");
        assertEquals(Outcome.UNKNOWN, submit().outcome());

        when(client.initiatePayout(anyLong(), any())).thenReturn(NixasoftReply.noAnswer(0, "timeout"));
        assertEquals(Outcome.UNKNOWN, submit().outcome());
    }

    @Test
    void neverReachingThemIsSafeToTryAgain() {
        when(client.initiatePayout(anyLong(), any())).thenReturn(NixasoftReply.notSent("connection refused"));

        assertEquals(Outcome.NOT_PROCESSED, submit().outcome());
    }

    @Test
    void onlyAnActiveBeneficiaryOfThisAccountCanBePaid() {
        assertNull(adapter.cannotPay(request()));

        PayoutRequest someoneElse = request();
        someoneElse.setInitiatorId(2L);
        assertNotNull(adapter.cannotPay(someoneElse));
        assertEquals(Outcome.FAILED, adapter.submit(7L, someoneElse, BigDecimal.TEN).outcome());
        verifyNoInteractions(client);
    }

    @Test
    void itIsOutOfTheWayUntilSetUp() {
        adapter.setVendorId(0);

        assertFalse(adapter.supports(0L));
        assertFalse(adapter.supports(7L));
        assertNull(adapter.maxAmount());
        assertNotNull(adapter.cannotPay(request()));
    }

    // ----------------------------------------------------------------

    private AttemptResult submit() {
        return adapter.submit(7L, request(), BigDecimal.TEN);
    }

    private static PayoutRequest request() {
        PayoutRequest request = new PayoutRequest();
        request.setInitiatorType("MERCHANT");
        request.setInitiatorId(1L);
        request.setAmount(new BigDecimal("1000"));
        request.setPaymentMode("IMPS");
        request.setBeneficiaryAccountNumber("1234567890");
        request.setBeneficiaryIFSC("HDFC0000001");
        request.setMerchantRefId("MER100");
        return request;
    }

    private void answers(int httpStatus, String json) {
        try {
            NixasoftReply reply = NixasoftReply.answered(httpStatus,
                    new ObjectMapper().readTree(json.replace('\'', '"')));
            when(client.initiatePayout(anyLong(), any())).thenReturn(reply);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
