package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Model.Payout.VendorBeneficiary.Status;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.PayoutTransactionRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** What the admin screen is told, and what its button may change. */
class NixasoftAdminServiceTest {

    private final NixasoftClient client = mock(NixasoftClient.class);
    private final VendorBeneficiaryRepository beneficiaries = mock(VendorBeneficiaryRepository.class);
    private final PayoutBankRepository banks = mock(PayoutBankRepository.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final PayoutTransactionRepository payouts = mock(PayoutTransactionRepository.class);
    private final NixasoftAdminService service = new NixasoftAdminService(client, beneficiaries, banks,
            merchants, mock(FranchiseRepository.class), payouts);

    @BeforeEach
    void setUp() {
        service.setVendorId(7);
    }

    @Test
    void theOverviewCountsEveryUnfinishedStateAsWaiting() {
        when(beneficiaries.countByStatus(7L)).thenReturn(List.of(
                new Object[]{Status.ACTIVE, 3L}, new Object[]{Status.PENDING, 2L},
                new Object[]{Status.UNKNOWN, 1L}, new Object[]{Status.FAILED, 4L}));
        when(beneficiaries.countBanksWithoutContact()).thenReturn(5L);

        assertEquals(new NixasoftAdminService.Overview(true, 3, 3, 4, 5), service.overview());
    }

    @Test
    void theBalanceIsReadWithTheirSpacedNames() throws Exception {
        answers(200, "{'statuscode':'TXN','message':'ok','Main Balance':'1,250.50','Upi Balance':'0',"
                + "'Pg Balance':'2.00','Lock Balance':'10'}");

        NixasoftAdminService.Balance balance = service.balance();

        assertTrue(balance.fetched());
        assertEquals(new BigDecimal("1250.50"), balance.main());
        assertEquals(new BigDecimal("10"), balance.lock());
    }

    @Test
    void aRefusalOrNoAnswerShowsNoNumbers() throws Exception {
        answers(401, "{'statuscode':'ERR','message':'Invalid token'}");
        assertEquals("Invalid token", service.balance().message());
        assertFalse(service.balance().fetched());

        when(client.getBalance(7L)).thenReturn(NixasoftReply.noAnswer(0, "timeout"));
        assertFalse(service.balance().fetched());
        assertNull(service.balance().main());
    }

    @Test
    void theListNamesTheAccount_andShowsOnlyTheLastFourDigits() {
        VendorBeneficiary row = new VendorBeneficiary();
        row.setPayoutBankId(5L);
        row.setBeneCode("UTB5");
        row.setStatus(Status.ACTIVE);
        PayoutBanks bank = new PayoutBanks("merchant", 1L, "Asha Rao", "HDFC Bank", "HDFC0000001", "Maharashtra",
                "1234567890");
        ReflectionTestUtils.setField(bank, "id", 5L);
        Merchant merchant = mock(Merchant.class);
        when(merchant.getId()).thenReturn(1L);
        when(merchant.getBusinessName()).thenReturn("Asha Stores");
        when(beneficiaries.findByVendorIdAndStatusIn(eq(7L), eq(EnumSet.of(Status.ACTIVE)), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(row)));
        when(banks.findAllById(any())).thenReturn(List.of(bank));
        when(merchants.findAllById(any())).thenReturn(List.of(merchant));

        NixasoftAdminService.Row shown = service.list("ACTIVE", 0, 15).getContent().get(0);

        assertEquals("Asha Stores", shown.accountName());
        assertEquals("XXXX7890", shown.accountNumber());
        assertNull(shown.nextCheckAt(), "an active one is not checked again");
    }

    @Test
    void theButtonResendsARefusedOne_orChecksAWaitingOne() {
        when(beneficiaries.tryAgain(eq(1L), eq(7L), eq(Status.FAILED), eq(Status.NOT_SENT), any())).thenReturn(1);
        when(beneficiaries.checkNow(eq(2L), eq(7L), any(), any())).thenReturn(1);

        assertTrue(service.checkAgain(1L).contains("sent"));
        assertTrue(service.checkAgain(2L).contains("checked"));
        assertThrows(IllegalArgumentException.class, () -> service.checkAgain(3L), "an active one stays as it is");
        verify(beneficiaries, never()).checkNow(eq(1L), anyLong(), any(), any());
    }

    @Test
    void pendingPayoutsNameTheAccount_andHideTheAccountNumber() {
        PayoutTransaction txn = new PayoutTransaction();
        txn.setMerchantRefId("MER100");
        txn.setInitiatorType("MERCHANT");
        txn.setInitiatorId(1L);
        txn.setAmount(new BigDecimal("1000"));
        txn.setBeneficiaryAccountNumber("1234567890");
        Merchant merchant = mock(Merchant.class);
        when(merchant.getId()).thenReturn(1L);
        when(merchant.getBusinessName()).thenReturn("Asha Stores");
        when(merchants.findAllById(any())).thenReturn(List.of(merchant));
        when(payouts.findByVendorIdAndStatus(eq(7L), eq(PayoutTransaction.PayoutStatus.PENDING),
                any(Pageable.class))).thenReturn(new PageImpl<>(List.of(txn)));

        NixasoftAdminService.PendingPayout shown = service.pendingPayouts(0, 10).getContent().get(0);

        assertEquals("Asha Stores", shown.accountName());
        assertEquals("XXXX7890", shown.accountNumber());
        assertEquals("MER100", shown.reference());
    }

    @Test
    void untilSetUp_nothingIsAsked() {
        service.setVendorId(0);

        assertFalse(service.overview().setUp());
        assertFalse(service.balance().fetched());
        assertTrue(service.list("ALL", 0, 15).isEmpty());
        assertTrue(service.pendingPayouts(0, 10).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.checkAgain(1L));
        verifyNoInteractions(client, merchants);
    }

    // ----------------------------------------------------------------

    private void answers(int httpStatus, String json) throws Exception {
        when(client.getBalance(7L)).thenReturn(NixasoftReply.answered(httpStatus,
                new ObjectMapper().readTree(json.replace('\'', '"'))));
    }
}
