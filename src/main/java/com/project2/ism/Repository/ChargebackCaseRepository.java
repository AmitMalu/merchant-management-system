package com.project2.ism.Repository;

import com.project2.ism.Model.Chargeback.ChargebackCase;
import com.project2.ism.Model.Chargeback.ChargebackResolution;
import com.project2.ism.Model.Chargeback.ChargebackStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;

public interface ChargebackCaseRepository extends JpaRepository<ChargebackCase, Long>, JpaSpecificationExecutor<ChargebackCase> {

    /** Every change to a case goes through this lock, so two admins (or an admin and the merchant) queue up. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ChargebackCase c WHERE c.id = :id")
    Optional<ChargebackCase> findByIdForUpdate(@Param("id") Long id);

    Optional<ChargebackCase> findByActiveTxnKey(String activeTxnKey);

    Optional<ChargebackCase> findByIdAndMerchantId(Long id, Long merchantId);

    long countByStatus(ChargebackStatus status);

    long countByResolution(ChargebackResolution resolution);

    long countByStatusIn(Collection<ChargebackStatus> statuses);

    long countByStatusInAndFollowUpDateLessThanEqual(Collection<ChargebackStatus> statuses, LocalDate date);

    long countByMerchantIdAndStatus(Long merchantId, ChargebackStatus status);

    long countByMerchantIdAndStatusIn(Long merchantId, Collection<ChargebackStatus> statuses);

    /** Total disputed amount of every case that was not cancelled. */
    @Query("SELECT COALESCE(SUM(c.disputedAmount), 0) FROM ChargebackCase c "
            + "WHERE c.resolution IS NULL OR c.resolution <> :cancelled")
    BigDecimal sumDisputedExcluding(@Param("cancelled") ChargebackResolution cancelled);

    /** Cases of this merchant that have a message from the admin side the merchant has not opened yet. */
    @Query("SELECT COUNT(c) FROM ChargebackCase c WHERE c.merchantId = :merchantId AND EXISTS ("
            + "SELECT e.id FROM ChargebackEvent e WHERE e.caseId = c.id AND e.visibleToMerchant = true "
            + "AND e.actorType <> com.project2.ism.Model.Chargeback.ChargebackActor.MERCHANT "
            + "AND (c.merchantLastSeenAt IS NULL OR e.createdAt > c.merchantLastSeenAt))")
    long countUnseenForMerchant(@Param("merchantId") Long merchantId);
}
