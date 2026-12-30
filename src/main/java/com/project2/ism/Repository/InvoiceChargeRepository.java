package com.project2.ism.Repository;

import com.project2.ism.Model.Bbps.BbpsTransaction;
import com.project2.ism.Model.CreditCard.CreditCardBillTransaction;
import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.Payout.PayoutTransaction;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * What a customer was charged between two moments (from included, to excluded), read from where each charge is
 * taken. Every sum is one row of [amount, count].
 *
 * The dates used never change after the row is made: a card settlement by the time it was settled, the others by
 * the time they were created. (A payout's completion time is rewritten by a repeated vendor callback, which could
 * move it into another month and bill it twice.)
 */
public interface InvoiceChargeRepository extends Repository<MerchantTransactionDetails, Long> {

    /** Card / POS settlement charges: the full fee taken from the merchant. */
    @Query("select coalesce(sum(m.grossCharge), 0), count(m) from MerchantTransactionDetails m "
            + "where m.merchant.id = :id and m.service = 'Settlement' and m.tranStatus = 'SETTLED' "
            + "and m.grossCharge > 0 "
            + "and m.updatedDateAndTimeOfTransaction >= :from and m.updatedDateAndTimeOfTransaction < :to")
    List<Object[]> settlementCharges(@Param("id") Long merchantId, @Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to);

    @Query("select coalesce(sum(p.charges), 0), count(p) from PayoutTransaction p "
            + "where p.initiatorType = :type and p.initiatorId = :id and p.status = :status and p.charges > 0 "
            + "and p.createdAt >= :from and p.createdAt < :to")
    List<Object[]> payoutCharges(@Param("type") String customerType, @Param("id") Long customerId,
                                 @Param("status") PayoutTransaction.PayoutStatus status,
                                 @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select coalesce(sum(c.charges), 0), count(c) from CreditCardBillTransaction c "
            + "where c.customerType = :type and c.merchantId = :id and c.status = :status and c.charges > 0 "
            + "and c.createdAt >= :from and c.createdAt < :to")
    List<Object[]> creditCardCharges(@Param("type") String customerType, @Param("id") Long customerId,
                                     @Param("status") CreditCardBillTransaction.Status status,
                                     @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Bill payments are made by merchants only. */
    @Query("select coalesce(sum(b.charges), 0), count(b) from BbpsTransaction b "
            + "where b.merchantId = :id and b.status = :status and b.charges > 0 "
            + "and b.createdAt >= :from and b.createdAt < :to")
    List<Object[]> billPaymentCharges(@Param("id") Long merchantId, @Param("status") BbpsTransaction.BbpsStatus status,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    // The same charges for every customer at once (GST summary: what has not been invoiced yet).

    @Query("select m.merchant.id, sum(m.grossCharge) from MerchantTransactionDetails m "
            + "where m.service = 'Settlement' and m.tranStatus = 'SETTLED' and m.grossCharge > 0 "
            + "and m.updatedDateAndTimeOfTransaction >= :from and m.updatedDateAndTimeOfTransaction < :to "
            + "group by m.merchant.id")
    List<Object[]> settlementByMerchant(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select p.initiatorType, p.initiatorId, sum(p.charges) from PayoutTransaction p "
            + "where p.status = :status and p.charges > 0 and p.createdAt >= :from and p.createdAt < :to "
            + "group by p.initiatorType, p.initiatorId")
    List<Object[]> payoutByCustomer(@Param("status") PayoutTransaction.PayoutStatus status,
                                    @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select c.customerType, c.merchantId, sum(c.charges) from CreditCardBillTransaction c "
            + "where c.status = :status and c.charges > 0 and c.createdAt >= :from and c.createdAt < :to "
            + "group by c.customerType, c.merchantId")
    List<Object[]> creditCardByCustomer(@Param("status") CreditCardBillTransaction.Status status,
                                        @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select b.merchantId, sum(b.charges) from BbpsTransaction b "
            + "where b.status = :status and b.charges > 0 and b.createdAt >= :from and b.createdAt < :to "
            + "group by b.merchantId")
    List<Object[]> billPaymentByMerchant(@Param("status") BbpsTransaction.BbpsStatus status,
                                         @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select m.id, m.businessName from Merchant m order by m.businessName")
    List<Object[]> merchantNames();

    @Query("select f.id, f.franchiseName from Franchise f order by f.franchiseName")
    List<Object[]> franchiseNames();
}
