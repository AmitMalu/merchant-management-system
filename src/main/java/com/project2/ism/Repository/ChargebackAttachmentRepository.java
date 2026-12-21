package com.project2.ism.Repository;

import com.project2.ism.Model.Chargeback.ChargebackAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChargebackAttachmentRepository extends JpaRepository<ChargebackAttachment, Long> {

    List<ChargebackAttachment> findByCaseIdOrderByCreatedAtAscIdAsc(Long caseId);

    List<ChargebackAttachment> findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc(Long caseId);

    /** Always look a file up WITH its case, so a file id from another case can never be opened by mistake. */
    Optional<ChargebackAttachment> findByIdAndCaseId(Long id, Long caseId);
}
