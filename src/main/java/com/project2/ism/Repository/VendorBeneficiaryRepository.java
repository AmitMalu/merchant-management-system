package com.project2.ism.Repository;

import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface VendorBeneficiaryRepository extends JpaRepository<VendorBeneficiary, Long> {

    List<VendorBeneficiary> findByPayoutBankId(Long payoutBankId);

    // ---- for the admin screen ----

    Page<VendorBeneficiary> findByVendorIdAndStatusIn(Long vendorId, Collection<VendorBeneficiary.Status> statuses,
                                                      Pageable page);

    String COUNT_BY_STATUS = "select v.status, count(v) from VendorBeneficiary v where v.vendorId = :vendorId "
            + "group by v.status";

    @Query(COUNT_BY_STATUS)
    List<Object[]> countByStatus(@Param("vendorId") Long vendorId);

    /** Verified banks that cannot be registered because the holder's email or mobile is missing. */
    String COUNT_BANKS_WITHOUT_CONTACT = "select count(b) from PayoutBanks b where b.verified = true "
            + "and (b.email is null or b.mobileNumber is null)";

    @Query(COUNT_BANKS_WITHOUT_CONTACT)
    long countBanksWithoutContact();

    /** Changes only the timing, so it cannot overwrite a status the background job has just saved. */
    String CHECK_NOW = "update VendorBeneficiary v set v.nextCheckAt = :now, v.checks = 0 "
            + "where v.id = :id and v.vendorId = :vendorId and v.status in :statuses";

    @Modifying
    @Query(CHECK_NOW)
    int checkNow(@Param("id") Long id, @Param("vendorId") Long vendorId,
                 @Param("statuses") Collection<VendorBeneficiary.Status> statuses,
                 @Param("now") LocalDateTime now);

    /** Puts a refused one back in line. */
    String TRY_AGAIN = "update VendorBeneficiary v set v.status = :notSent, v.sends = 0, v.checks = 0, "
            + "v.nextCheckAt = :now, v.updatedAt = :now "
            + "where v.id = :id and v.vendorId = :vendorId and v.status = :failed";

    @Modifying
    @Query(TRY_AGAIN)
    int tryAgain(@Param("id") Long id, @Param("vendorId") Long vendorId,
                 @Param("failed") VendorBeneficiary.Status failed,
                 @Param("notSent") VendorBeneficiary.Status notSent,
                 @Param("now") LocalDateTime now);

    List<VendorBeneficiary> findTop20ByVendorIdAndStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
            Long vendorId, Collection<VendorBeneficiary.Status> statuses, LocalDateTime now);

    /** The registrations of one account's saved bank, found by the account number and IFSC a payout carries. */
    String FOR_ACCOUNT = "select v from VendorBeneficiary v, PayoutBanks b where v.payoutBankId = b.id "
            + "and v.vendorId = :vendorId and v.status = :status and upper(b.customerType) = upper(:customerType) "
            + "and b.customerId = :customerId and b.accountNumber = :accountNumber and upper(b.ifscCode) = upper(:ifsc)";

    @Query(FOR_ACCOUNT)
    List<VendorBeneficiary> findForAccount(@Param("vendorId") Long vendorId,
                                           @Param("status") VendorBeneficiary.Status status,
                                           @Param("customerType") String customerType,
                                           @Param("customerId") Long customerId,
                                           @Param("accountNumber") String accountNumber,
                                           @Param("ifsc") String ifsc);

    /** Verified banks with an email and mobile that were never put in line for this vendor. */
    String BANKS_NOT_REGISTERED = "select b from PayoutBanks b where b.verified = true and b.email is not null "
            + "and b.mobileNumber is not null and not exists (select v.id from VendorBeneficiary v "
            + "where v.vendorId = :vendorId and v.payoutBankId = b.id) order by b.id";

    @Query(BANKS_NOT_REGISTERED)
    List<PayoutBanks> findBanksNotRegistered(@Param("vendorId") Long vendorId, Pageable page);
}
