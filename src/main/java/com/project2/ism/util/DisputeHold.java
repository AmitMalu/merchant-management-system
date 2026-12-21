package com.project2.ism.util;

import com.project2.ism.Model.MerchantWallet;

import java.math.BigDecimal;

/**
 * The one place that decides whether a merchant wallet debit would eat into money held for chargeback cases.
 *
 * Every path that takes money out of a merchant wallet (payout, bill payment, credit card bill payment, admin
 * adjustment and franchise transfer) calls {@link #requireWithdrawable} while it holds the wallet row lock, so the
 * check and the debit see the same balance. Credits never call it.
 *
 * It does not look at the lien (cutOfAmount): that rule is enforced only by payout, as before.
 */
public final class DisputeHold {

    private DisputeHold() {
    }

    /** The amount held for chargeback cases; zero when none (or when the column is still empty). */
    public static BigDecimal of(MerchantWallet wallet) {
        if (wallet == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal hold = wallet.getDisputeHoldAmount();
        return hold == null || hold.signum() < 0 ? BigDecimal.ZERO : hold;
    }

    /** The balance that can be used right now: the available balance minus the held amount (never below zero). */
    public static BigDecimal withdrawable(MerchantWallet wallet) {
        BigDecimal available = wallet.getAvailableBalance() == null ? BigDecimal.ZERO : wallet.getAvailableBalance();
        BigDecimal usable = available.subtract(of(wallet));
        return usable.signum() < 0 ? BigDecimal.ZERO : usable;
    }

    /**
     * Throws when taking {@code debit} out of the wallet would leave less than the held amount.
     * The balance is read from the wallet object, which the caller has just locked.
     */
    public static void requireWithdrawable(MerchantWallet wallet, BigDecimal debit) {
        BigDecimal hold = of(wallet);
        if (hold.signum() == 0 || debit == null || debit.signum() <= 0) {
            return;
        }
        BigDecimal available = wallet.getAvailableBalance() == null ? BigDecimal.ZERO : wallet.getAvailableBalance();
        if (available.subtract(debit).compareTo(hold) < 0) {
            throw new IllegalStateException("Insufficient withdrawable balance. " + hold.toPlainString()
                    + " is held for chargeback cases. Withdrawable: " + withdrawable(wallet).toPlainString()
                    + ", Required: " + debit.toPlainString());
        }
    }
}
