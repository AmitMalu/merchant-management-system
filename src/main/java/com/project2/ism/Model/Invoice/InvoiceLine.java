package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** One service on an invoice. The amounts include GST; taxable + gst = total, always. */
@Entity
@Table(name = "invoice_lines")
public class InvoiceLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Enumerated(EnumType.STRING)
    @Column(name = "service_type", nullable = false, length = 30, columnDefinition = "varchar(30)")
    private InvoiceServiceType serviceType;

    @Column(nullable = false)
    private String description;

    @Column(name = "txn_count", nullable = false)
    private long txnCount;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal taxable;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal cgst;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal sgst;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal igst;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal total;

    public Long getId() { return id; }
    public Invoice getInvoice() { return invoice; }
    public void setInvoice(Invoice invoice) { this.invoice = invoice; }
    public InvoiceServiceType getServiceType() { return serviceType; }
    public void setServiceType(InvoiceServiceType serviceType) { this.serviceType = serviceType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public long getTxnCount() { return txnCount; }
    public void setTxnCount(long txnCount) { this.txnCount = txnCount; }
    public BigDecimal getTaxable() { return taxable; }
    public void setTaxable(BigDecimal taxable) { this.taxable = taxable; }
    public BigDecimal getCgst() { return cgst; }
    public void setCgst(BigDecimal cgst) { this.cgst = cgst; }
    public BigDecimal getSgst() { return sgst; }
    public void setSgst(BigDecimal sgst) { this.sgst = sgst; }
    public BigDecimal getIgst() { return igst; }
    public void setIgst(BigDecimal igst) { this.igst = igst; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal total) { this.total = total; }
}
