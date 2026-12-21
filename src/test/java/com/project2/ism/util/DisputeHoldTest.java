package com.project2.ism.util;

import com.project2.ism.Model.MerchantWallet;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** The rule that money held for chargeback cases cannot be taken out of a merchant wallet. */
class DisputeHoldTest {

    private static MerchantWallet wallet(String available, String hold) {
        MerchantWallet w = new MerchantWallet();
        w.setAvailableBalance(new BigDecimal(available));
        if (hold != null) {
            w.setDisputeHoldAmount(new BigDecimal(hold));
        }
        return w;
    }

    @Test
    void aWalletWithoutAHold_canBeDebitedAsBefore() {
        MerchantWallet w = wallet("1000", null);
        assertEquals(0, DisputeHold.of(w).signum());
        assertDoesNotThrow(() -> DisputeHold.requireWithdrawable(w, new BigDecimal("1000")));
    }

    @Test
    void aColumnThatIsStillEmptyInTheDatabase_countsAsNoHold() {
        MerchantWallet w = wallet("500", null);
        w.setDisputeHoldAmount(null);
        assertEquals(BigDecimal.ZERO, w.getDisputeHoldAmount());
        assertDoesNotThrow(() -> DisputeHold.requireWithdrawable(w, new BigDecimal("500")));
    }

    @Test
    void aDebitThatLeavesTheHeldAmount_isAllowed() {
        MerchantWallet w = wallet("1000", "400");
        assertDoesNotThrow(() -> DisputeHold.requireWithdrawable(w, new BigDecimal("600")));
    }

    @Test
    void aDebitThatEatsIntoTheHeldAmount_isRefused_withAClearMessage() {
        MerchantWallet w = wallet("1000", "400");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> DisputeHold.requireWithdrawable(w, new BigDecimal("600.01")));
        assertTrue(e.getMessage().contains("400"), e.getMessage());
        assertTrue(e.getMessage().contains("chargeback"), e.getMessage());
        assertEquals(new BigDecimal("1000"), w.getAvailableBalance(), "the check must not change the wallet");
    }

    @Test
    void whenTheHoldIsMoreThanTheBalance_nothingCanBeTakenOut() {
        MerchantWallet w = wallet("100", "400");
        assertEquals(0, DisputeHold.withdrawable(w).signum());
        assertThrows(IllegalStateException.class, () -> DisputeHold.requireWithdrawable(w, new BigDecimal("1")));
    }

    @Test
    void withdrawableIsTheBalanceMinusTheHold_neverNegative() {
        assertEquals(new BigDecimal("600"), DisputeHold.withdrawable(wallet("1000", "400")));
        assertEquals(0, DisputeHold.withdrawable(wallet("-50", "0")).signum());
    }

    @Test
    void aNegativeOrMissingHoldValueIsIgnored() {
        assertEquals(BigDecimal.ZERO, DisputeHold.of(wallet("100", "-5")));
        assertEquals(BigDecimal.ZERO, DisputeHold.of(null));
    }
}
