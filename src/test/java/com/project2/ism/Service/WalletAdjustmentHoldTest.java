package com.project2.ism.Service;

import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.FranchiseTransDetRepository;
import com.project2.ism.Repository.FranchiseWalletRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.MerchantTransDetRepository;
import com.project2.ism.Repository.MerchantWalletRepository;
import com.project2.ism.Service.Monitoring.TransactionEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * An admin adjustment or a franchise pull is a debit too: it must not take money that is held for a chargeback.
 * Credits are never blocked.
 */
class WalletAdjustmentHoldTest {

    private static final Long MERCHANT = 9L;

    private MerchantTransDetRepository ledger;
    private WalletAdjustmentService service;
    private MerchantWallet wallet;

    @BeforeEach
    void setUp() {
        MerchantRepository merchants = mock(MerchantRepository.class);
        MerchantWalletRepository wallets = mock(MerchantWalletRepository.class);
        ledger = mock(MerchantTransDetRepository.class);
        service = new WalletAdjustmentService(mock(FranchiseRepository.class), merchants,
                mock(FranchiseWalletRepository.class), wallets, mock(FranchiseTransDetRepository.class), ledger,
                mock(TransactionEventService.class));

        Merchant merchant = new Merchant();
        merchant.setId(MERCHANT);
        when(merchants.findById(MERCHANT)).thenReturn(Optional.of(merchant));

        wallet = new MerchantWallet();
        wallet.setAvailableBalance(new BigDecimal("1000.00"));
        wallet.setDisputeHoldAmount(new BigDecimal("700.00"));
        when(wallets.findByMerchantIdForUpdate(MERCHANT)).thenReturn(Optional.of(wallet));
        when(ledger.save(any(MerchantTransactionDetails.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void aDebitThatWouldEatIntoTheHeldAmount_isRefused_andNothingIsWritten() {
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> service.adjustMerchantWallet(MERCHANT, "DEBIT", new BigDecimal("400.00"), "test", "FRANCHISE_WALLET_TRANSFER"));

        assertTrue(e.getMessage().contains("held for chargeback"), e.getMessage());
        assertEquals(new BigDecimal("1000.00"), wallet.getAvailableBalance());
        verify(ledger, never()).save(any(MerchantTransactionDetails.class));
    }

    @Test
    void aDebitThatLeavesTheHeldAmount_goesThrough() {
        service.adjustMerchantWallet(MERCHANT, "DEBIT", new BigDecimal("300.00"), "test", "ADMIN_ADJUSTMENT");

        assertEquals(new BigDecimal("700.00"), wallet.getAvailableBalance());
        verify(ledger).save(any(MerchantTransactionDetails.class));
    }

    @Test
    void aCredit_isNeverBlockedByTheHold() {
        service.adjustMerchantWallet(MERCHANT, "CREDIT", new BigDecimal("50.00"), "test", "ADMIN_ADJUSTMENT");

        assertEquals(new BigDecimal("1050.00"), wallet.getAvailableBalance());
    }
}
