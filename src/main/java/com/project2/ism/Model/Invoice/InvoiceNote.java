package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A GST credit or debit note against an issued invoice. It is numbered and final the moment it is made: a wrong note
 * is corrected by a note of the other kind. The amount includes GST, like the charges on the invoice.
 */
@Entity
@Table(name = "invoice_notes", indexes = @Index(name = "ix_invoice_note_invoice", columnList = "invoice_id"))
public class InvoiceNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "note_number", unique = true, nullable = false, length = 16)
    private String noteNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "note_type", nullable = false, length = 10, columnDefinition = "varchar(10)")
    private InvoiceNoteType noteType;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Invoice invoice;

    @Column(name = "reason", nullable = false, length = 250)
    private String reason;

    @Column(name = "taxable", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxable;

    @Column(name = "cgst", nullable = false, precision = 19, scale = 2)
    private BigDecimal cgst;

    @Column(name = "sgst", nullable = false, precision = 19, scale = 2)
    private BigDecimal sgst;

    @Column(name = "igst", nullable = false, precision = 19, scale = 2)
    private BigDecimal igst;

    @Column(name = "total", nullable = false, precision = 19, scale = 2)
    private BigDecimal total;

    @Column(name = "note_date", nullable = false)
    private LocalDate noteDate;

    /** The amount was also put back into the customer's wallet, in the same database transaction. */
    @Column(name = "wallet_returned", nullable = false)
    private boolean walletReturned;

    /** Sent by the screen: the same request made twice (double click, retry) makes one note and one wallet credit. */
    @Column(name = "request_id", unique = true, nullable = false, length = 64)
    private String requestId;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public Long getId() { return id; }

    public String getNoteNumber() { return noteNumber; }
    public void setNoteNumber(String noteNumber) { this.noteNumber = noteNumber; }

    public InvoiceNoteType getNoteType() { return noteType; }
    public void setNoteType(InvoiceNoteType noteType) { this.noteType = noteType; }

    public Invoice getInvoice() { return invoice; }
    public void setInvoice(Invoice invoice) { this.invoice = invoice; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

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

    public LocalDate getNoteDate() { return noteDate; }
    public void setNoteDate(LocalDate noteDate) { this.noteDate = noteDate; }

    public boolean isWalletReturned() { return walletReturned; }
    public void setWalletReturned(boolean walletReturned) { this.walletReturned = walletReturned; }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
