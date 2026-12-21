package com.project2.ism.Service.Chargeback;

import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.MerchantTransDetRepository;
import com.project2.ism.Repository.MerchantWalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The only place a chargeback touches a merchant wallet.
 *
 * Every method must run inside the caller's transaction (MANDATORY) and takes the wallet row lock first, so it sees the
 * latest balance and queues behind a payout or a bill payment on the same wallet. The case row is always locked BEFORE
 * the wallet by the caller, and no other flow locks a case, so the two locks cannot deadlock.
 */
@Service
public class ChargebackMoneyService {

    public record DebitResult(Long ledgerId, BigDecimal balanceBefore, BigDecimal balanceAfter) {
    }

    private final MerchantWalletRepository wallets;
    private final MerchantTransDetRepository ledger;
    private final MerchantRepository merchants;

    public ChargebackMoneyService(MerchantWalletRepository wallets, MerchantTransDetRepository ledger,
                                  MerchantRepository merchants) {
        this.wallets = wallets;
        this.ledger = ledger;
        this.merchants = merchants;
    }

    /** Puts the amount under lien: it stays in the wallet but cannot be withdrawn or spent. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markLien(Long merchantId, BigDecimal amount) {
        MerchantWallet wallet = lockWallet(merchantId);
        wallet.setDisputeHoldAmount(wallet.getDisputeHoldAmount().add(amount));
        wallets.save(wallet);
    }

    /** Takes the amount off the lien again (case won or cancelled). Never goes below zero. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseLien(Long merchantId, BigDecimal amount) {
        MerchantWallet wallet = lockWallet(merchantId);
        wallet.setDisputeHoldAmount(lessHold(wallet.getDisputeHoldAmount(), amount));
        wallets.save(wallet);
    }

    /**
     * The case was lost: take the lien off and debit the disputed amount from the wallet, with one ledger row.
     * The debit is allowed to leave the wallet negative: the money already went to the cardholder.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DebitResult debitForLostCase(Long merchantId, BigDecimal lienToRelease, BigDecimal debit, String caseNumber,
                                        String transactionRef, String bankReference) {
        MerchantWallet wallet = lockWallet(merchantId);
        Merchant merchant = merchants.findById(merchantId)
                .orElseThrow(() -> new IllegalStateException("Merchant not found: " + merchantId));

        BigDecimal before = wallet.getAvailableBalance() == null ? BigDecimal.ZERO : wallet.getAvailableBalance();
        BigDecimal after = before.subtract(debit);
        LocalDateTime now = LocalDateTime.now();

        wallet.setDisputeHoldAmount(lessHold(wallet.getDisputeHoldAmount(), lienToRelease));
        wallet.setAvailableBalance(after);
        wallet.setLastUpdatedAmount(debit.negate());
        wallet.setLastUpdatedAt(now);
        wallets.save(wallet);

        MerchantTransactionDetails row = new MerchantTransactionDetails();
        row.setMerchant(merchant);
        row.setAmount(debit.negate());
        row.setNetAmount(debit.negate());
        row.setBalBeforeTran(before);
        row.setBalAfterTran(after);
        row.setFinalBalance(after);
        row.setActionOnBalance("DEBIT");
        row.setTransactionType("DEBIT");
        row.setTranStatus("SUCCESS");
        row.setService("CHARGEBACK");
        row.setVendorTransactionId(transactionRef);
        row.setBankRefId(bankReference);
        row.setNarration("Chargeback " + caseNumber);
        row.setRemarks("Chargeback " + caseNumber + " lost: transaction " + transactionRef);
        row.setTransactionDate(now);
        row.setUpdatedDateAndTimeOfTransaction(now);
        row = ledger.save(row);

        return new DebitResult(row.getTransactionId(), before, after);
    }

    private MerchantWallet lockWallet(Long merchantId) {
        return wallets.findByMerchantIdForUpdate(merchantId)
                .orElseThrow(() -> new IllegalStateException("Merchant wallet not found: " + merchantId));
    }

    private static BigDecimal lessHold(BigDecimal hold, BigDecimal amount) {
        BigDecimal left = hold.subtract(amount);
        return left.signum() < 0 ? BigDecimal.ZERO : left;
    }
}
