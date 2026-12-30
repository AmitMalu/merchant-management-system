package com.project2.ism.Repository;

import com.project2.ism.Model.Invoice.InvoiceNote;
import com.project2.ism.Model.Invoice.InvoiceNoteType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface InvoiceNoteRepository extends JpaRepository<InvoiceNote, Long> {

    List<InvoiceNote> findByInvoiceIdOrderById(Long invoiceId);

    Optional<InvoiceNote> findByRequestId(String requestId);

    @Query("select n from InvoiceNote n join fetch n.invoice where n.noteDate >= :from and n.noteDate <= :to "
            + "order by n.noteDate, n.id")
    List<InvoiceNote> findDated(@Param("from") java.time.LocalDate from, @Param("to") java.time.LocalDate to);

    @Query("select coalesce(sum(n.total), 0) from InvoiceNote n where n.invoice.id = :invoiceId and n.noteType = :type")
    BigDecimal sumByInvoice(@Param("invoiceId") Long invoiceId, @Param("type") InvoiceNoteType type);

    /** Every filter is optional (null = all). "q" is already lower case and wrapped in %. */
    @Query(value = "select n from InvoiceNote n join fetch n.invoice i where (:type is null or n.noteType = :type) "
            + "and (:q is null or lower(n.noteNumber) like :q or lower(i.invoiceNumber) like :q "
            + "or lower(i.buyerName) like :q or lower(i.buyerTradeName) like :q) order by n.id desc",
            countQuery = "select count(n) from InvoiceNote n join n.invoice i where (:type is null or n.noteType = :type) "
                    + "and (:q is null or lower(n.noteNumber) like :q or lower(i.invoiceNumber) like :q "
                    + "or lower(i.buyerName) like :q or lower(i.buyerTradeName) like :q)")
    Page<InvoiceNote> search(@Param("type") InvoiceNoteType type, @Param("q") String q, Pageable pageable);
}
