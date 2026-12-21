package com.project2.ism.Service.Chargeback;

import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.MerchantTransDetRepository;
import com.project2.ism.Repository.MerchantWalletRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** How a chargeback changes the merchant wallet: the lien, its release, and the debit of a lost case. */
class ChargebackMoneyServiceTest {

    private static final Long MERCHANT = 5L;

    private MerchantWalletRepository wallets;
    private MerchantTransDetRepository ledger;
    private ChargebackMoneyService service;
    private MerchantWallet wallet;

    @BeforeEach
    void setUp() {
        wallets = mock(MerchantWalletRepository.class);
        ledger = mock(MerchantTransDetRepository.class);
        MerchantRepository merchants = mock(MerchantRepository.class);
        service = new ChargebackMoneyService(wallets, ledger, merchants);

        Merchant m = new Merchant();
        m.setId(MERCHANT);
        when(merchants.findById(MERCHANT)).thenReturn(Optional.of(m));
        wallet = new MerchantWallet();
        wallet.setAvailableBalance(new BigDecimal("100.00"));
        when(wallets.findByMerchantIdForUpdate(MERCHANT)).thenReturn(Optional.of(wallet));
        when(ledger.save(any(MerchantTransactionDetails.class))).thenAnswer(i -> {
            MerchantTransactionDetails row = i.getArgument(0);
            ReflectionTestUtils.setField(row, "transactionId", 9001L);
            return row;
        });
    }

    @Test
    void theLienIsAdded_andSeveralCasesAddUp_withoutTouchingTheBalance() {
        service.markLien(MERCHANT, new BigDecimal("250.00"));
        service.markLien(MERCHANT, new BigDecimal("100.00"));

        assertEquals(new BigDecimal("350.00"), wallet.getDisputeHoldAmount());
        assertEquals(new BigDecimal("100.00"), wallet.getAvailableBalance(), "a lien holds money, it does not move it");
        verify(wallets, times(2)).save(wallet);
    }

    @Test
    void releasingTheLien_takesOffOnlyThatCase_andNeverGoesBelowZero() {
        wallet.setDisputeHoldAmount(new BigDecimal("350.00"));

        service.releaseLien(MERCHANT, new BigDecimal("250.00"));
        assertEquals(new BigDecimal("100.00"), wallet.getDisputeHoldAmount());

        service.releaseLien(MERCHANT, new BigDecimal("999.00"));
        assertEquals(0, wallet.getDisputeHoldAmount().signum());
    }

    @Test
    void aLostCaseDebitsTheWallet_evenBelowZero_andWritesOneLedgerRow() {
        wallet.setDisputeHoldAmount(new BigDecimal("250.00"));

        ChargebackMoneyService.DebitResult r = service.debitForLostCase(MERCHANT, new BigDecimal("250.00"),
                new BigDecimal("250.00"), "CB-000007", "TXN-1", "BANK-9");

        assertEquals(new BigDecimal("100.00"), r.balanceBefore());
        assertEquals(new BigDecimal("-150.00"), r.balanceAfter());
        assertEquals(new BigDecimal("-150.00"), wallet.getAvailableBalance());
        assertEquals(0, wallet.getDisputeHoldAmount().signum(), "the lien is released in the same step");
        assertEquals(9001L, r.ledgerId());

        ArgumentCaptor<MerchantTransactionDetails> rows = ArgumentCaptor.forClass(MerchantTransactionDetails.class);
        verify(ledger, times(1)).save(rows.capture());
        MerchantTransactionDetails row = rows.getValue();
        assertEquals(new BigDecimal("-250.00"), row.getAmount());
        assertEquals("DEBIT", row.getActionOnBalance());
        assertEquals("CHARGEBACK", row.getService());
        assertEquals("SUCCESS", row.getTranStatus());
        assertEquals(new BigDecimal("100.00"), row.getBalBeforeTran());
        assertEquals(new BigDecimal("-150.00"), row.getBalAfterTran());
        assertEquals("TXN-1", row.getVendorTransactionId());
        assertEquals("BANK-9", row.getBankRefId());
        assertTrue(row.getNarration().contains("CB-000007"));
    }

    @Test
    void aMerchantWithoutAWallet_stopsTheStep() {
        when(wallets.findByMerchantIdForUpdate(77L)).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> service.markLien(77L, BigDecimal.TEN));
        assertThrows(IllegalStateException.class, () -> service.releaseLien(77L, BigDecimal.TEN));
        verify(ledger, never()).save(any());
    }

    @Test
    void everyWalletStepMustRunInsideTheCallersTransaction() throws Exception {
        for (String name : new String[]{"markLien", "releaseLien", "debitForLostCase"}) {
            var method = java.util.Arrays.stream(ChargebackMoneyService.class.getDeclaredMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
            Transactional t = method.getAnnotation(Transactional.class);
            assertNotNull(t, name + " needs @Transactional");
            assertEquals(Propagation.MANDATORY, t.propagation(), name);
        }
    }
}
