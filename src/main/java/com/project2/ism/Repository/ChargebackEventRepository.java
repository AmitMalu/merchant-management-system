package com.project2.ism.Repository;

import com.project2.ism.Model.Chargeback.ChargebackEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChargebackEventRepository extends JpaRepository<ChargebackEvent, Long> {

    List<ChargebackEvent> findByCaseIdOrderByCreatedAtAscIdAsc(Long caseId);

    List<ChargebackEvent> findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc(Long caseId);
}
