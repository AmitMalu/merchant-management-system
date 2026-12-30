package com.project2.ism.Repository;

import com.project2.ism.Model.Invoice.TdsRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TdsRecordRepository extends JpaRepository<TdsRecord, Long> {

    Optional<TdsRecord> findByFranchiseIdAndPeriod(Long franchiseId, String period);

    List<TdsRecord> findByPeriodIn(Collection<String> periods);

    /** [franchiseId, year, month, commission] of the commission credited to franchise wallets. */
    @Query("select f.franchise.id, year(f.updatedDateAndTimeOfTransaction), month(f.updatedDateAndTimeOfTransaction), "
            + "sum(f.netAmount) from FranchiseTransactionDetails f "
            + "where f.service = 'COMMISSION' and f.tranStatus = 'SETTLED' and f.netAmount > 0 "
            + "and f.updatedDateAndTimeOfTransaction >= :from and f.updatedDateAndTimeOfTransaction < :to "
            + "group by f.franchise.id, year(f.updatedDateAndTimeOfTransaction), month(f.updatedDateAndTimeOfTransaction)")
    List<Object[]> monthlyCommission(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("select f.id, f.franchiseName, f.panNumber from Franchise f where f.id in :ids")
    List<Object[]> franchises(@Param("ids") Collection<Long> ids);
}
