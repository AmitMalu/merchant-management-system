package com.project2.ism.Service;

import com.project2.ism.DTO.TempDTOs.SettlementResultDTO;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.*;
import com.project2.ism.Service.Monitoring.TransactionEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * A transaction on risk hold must not be settled by any route. The hold used to be checked only when a manual batch
 * was built; instant settlement and the franchise bulk settlement call settleOneEnhanced directly.
 */
class SettlementRiskHoldTest {

    private VendorTransactionsRepository vendorRepo;
    private MerchantWalletRepository walletRepo;
    private MerchantRepository merchantRepo;
    private EnhancedSettlementService2 service;

    @BeforeEach
    void setUp() {
        vendorRepo = mock(VendorTransactionsRepository.class);
        walletRepo = mock(MerchantWalletRepository.class);
        merchantRepo = mock(MerchantRepository.class);
        service = new EnhancedSettlementService2(
                mock(ProductSerialsRepository.class), mock(ProductRepository.class), vendorRepo,
                mock(MerchantSettlementBatchRepository.class), walletRepo, merchantRepo,
                mock(MerchantTransDetRepository.class), mock(CustomerSchemeAssignmentRepository.class),
                mock(CardRateRepository.class), mock(FranchiseWalletRepository.class),
                mock(FranchiseTransDetRepository.class), mock(SettlementBatchCandidateRepository.class),
                mock(SettlementAsyncProcessor.class), mock(EntityHistoryRepository.class),
                mock(TransactionEventService.class));
    }

    private VendorTransactions txn(boolean riskHold) {
        VendorTransactions vt = new VendorTransactions();
        vt.setTransactionReferenceId("TX1");
        vt.setSettled(false);
        vt.setRiskHold(riskHold);
        vt.setRiskHoldReason(riskHold ? "card velocity" : null);
        return vt;
    }

    @Test
    void aHeldTransaction_isNotSettled_andNoWalletIsTouched() {
        when(vendorRepo.findByTransactionReferenceId("TX1")).thenReturn(Optional.of(txn(true)));

        SettlementResultDTO result = service.settleOneEnhanced(1L, 10L, "TX1");

        assertEquals("FAILED", result.getStatus());
        assertTrue(result.getMessage().contains("risk hold"), result.getMessage());
        verifyNoInteractions(walletRepo, merchantRepo);
        verify(vendorRepo, never()).save(any());
    }

    @Test
    void aTransactionWithoutAHold_goesPastTheHoldCheck() {
        when(vendorRepo.findByTransactionReferenceId("TX1")).thenReturn(Optional.of(txn(false)));

        // The merchant is not set up in this test, so settlement stops there - but only AFTER the hold check.
        service.settleOneEnhanced(1L, 10L, "TX1");

        verify(merchantRepo).findById(1L);
    }
}
