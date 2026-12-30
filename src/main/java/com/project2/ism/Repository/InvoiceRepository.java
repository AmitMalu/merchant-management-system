package com.project2.ism.Repository;

import com.project2.ism.Model.Invoice.Invoice;
import com.project2.ism.Model.Invoice.InvoiceStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

    Optional<Invoice> findByCustomerTypeAndCustomerIdAndPeriod(String customerType, Long customerId, String period);

    /** A customer's own invoices: always filtered by type AND id (merchant and franchise ids overlap). */
    Page<Invoice> findByCustomerTypeAndCustomerIdAndStatusOrderByPeriodDesc(String customerType, Long customerId,
                                                                            InvoiceStatus status, Pageable pageable);

    Optional<Invoice> findByIdAndCustomerTypeAndCustomerIdAndStatus(Long id, String customerType, Long customerId,
                                                                    InvoiceStatus status);

    java.util.List<Invoice> findByStatusAndInvoiceDateBetweenOrderByInvoiceDateAscIdAsc(
            InvoiceStatus status, java.time.LocalDate from, java.time.LocalDate to);

    java.util.List<Invoice> findByPeriod(String period);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invoice i where i.id = :id")
    Optional<Invoice> findByIdForUpdate(@Param("id") Long id);

    /** Every filter is optional (null = all). "q" is already lower case and wrapped in %. */
    @Query("select i from Invoice i where (:status is null or i.status = :status) "
            + "and (:customerType is null or i.customerType = :customerType) "
            + "and (:period is null or i.period = :period) "
            + "and (:q is null or lower(i.buyerName) like :q or lower(i.buyerTradeName) like :q "
            + "or lower(i.invoiceNumber) like :q) "
            + "order by i.id desc")
    Page<Invoice> search(@Param("status") InvoiceStatus status, @Param("customerType") String customerType,
                         @Param("period") String period, @Param("q") String q, Pageable pageable);

    /** [count, total, gst] of the invoices in one status. */
    @Query("select count(i), coalesce(sum(i.total), 0), coalesce(sum(i.cgst + i.sgst + i.igst), 0) "
            + "from Invoice i where i.status = :status")
    java.util.List<Object[]> totals(@Param("status") InvoiceStatus status);
}
