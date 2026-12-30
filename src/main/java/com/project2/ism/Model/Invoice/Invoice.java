package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A GST invoice for the charges one merchant or franchise paid in one month. The seller and buyer details are copied
 * onto the invoice, so a later change of address or GST number does not change an invoice already made.
 * One invoice per customer per month.
 */
@Entity
@Table(name = "invoices", uniqueConstraints = @UniqueConstraint(name = "uk_invoice_customer_period",
        columnNames = {"customer_type", "customer_id", "period"}))
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "invoice_number", unique = true, length = 16)
    private String invoiceNumber;

    @Column(name = "customer_type", nullable = false, length = 20)
    private String customerType;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "period", nullable = false, length = 7)
    private String period;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "varchar(20)")
    private InvoiceStatus status;

    @Column(name = "seller_name")
    private String sellerName;

    @Column(name = "seller_address", length = 500)
    private String sellerAddress;

    @Column(name = "seller_gstin")
    private String sellerGstin;

    @Column(name = "sac_code")
    private String sacCode;

    @Column(name = "buyer_name")
    private String buyerName;

    @Column(name = "buyer_trade_name")
    private String buyerTradeName;

    @Column(name = "buyer_gstin")
    private String buyerGstin;

    @Column(name = "buyer_pan")
    private String buyerPan;

    @Column(name = "buyer_address", length = 500)
    private String buyerAddress;

    @Column(name = "buyer_email")
    private String buyerEmail;

    @Column(name = "buyer_phone")
    private String buyerPhone;

    @Column(name = "place_of_supply_code")
    private String placeOfSupplyCode;

    @Column(name = "gst_rate", precision = 19, scale = 2)
    private BigDecimal gstRate;

    @Column(name = "taxable", precision = 19, scale = 2)
    private BigDecimal taxable;

    @Column(name = "cgst", precision = 19, scale = 2)
    private BigDecimal cgst;

    @Column(name = "sgst", precision = 19, scale = 2)
    private BigDecimal sgst;

    @Column(name = "igst", precision = 19, scale = 2)
    private BigDecimal igst;

    @Column(name = "total", precision = 19, scale = 2)
    private BigDecimal total;

    @Column(name = "invoice_date")
    private LocalDate invoiceDate;

    @Column(name = "created_by")
    private String createdBy;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "issued_by")
    private String issuedBy;

    @Column(name = "issued_at")
    private LocalDateTime issuedAt;

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<InvoiceLine> lines = new ArrayList<>();

    public Long getId() { return id; }
    public List<InvoiceLine> getLines() { return lines; }

    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public String getCustomerType() { return customerType; }
    public void setCustomerType(String customerType) { this.customerType = customerType; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public InvoiceStatus getStatus() { return status; }
    public void setStatus(InvoiceStatus status) { this.status = status; }
    public String getSellerName() { return sellerName; }
    public void setSellerName(String sellerName) { this.sellerName = sellerName; }
    public String getSellerAddress() { return sellerAddress; }
    public void setSellerAddress(String sellerAddress) { this.sellerAddress = sellerAddress; }
    public String getSellerGstin() { return sellerGstin; }
    public void setSellerGstin(String sellerGstin) { this.sellerGstin = sellerGstin; }
    public String getSacCode() { return sacCode; }
    public void setSacCode(String sacCode) { this.sacCode = sacCode; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public String getBuyerTradeName() { return buyerTradeName; }
    public void setBuyerTradeName(String buyerTradeName) { this.buyerTradeName = buyerTradeName; }
    public String getBuyerGstin() { return buyerGstin; }
    public void setBuyerGstin(String buyerGstin) { this.buyerGstin = buyerGstin; }
    public String getBuyerPan() { return buyerPan; }
    public void setBuyerPan(String buyerPan) { this.buyerPan = buyerPan; }
    public String getBuyerAddress() { return buyerAddress; }
    public void setBuyerAddress(String buyerAddress) { this.buyerAddress = buyerAddress; }
    public String getBuyerEmail() { return buyerEmail; }
    public void setBuyerEmail(String buyerEmail) { this.buyerEmail = buyerEmail; }
    public String getBuyerPhone() { return buyerPhone; }
    public void setBuyerPhone(String buyerPhone) { this.buyerPhone = buyerPhone; }
    public String getPlaceOfSupplyCode() { return placeOfSupplyCode; }
    public void setPlaceOfSupplyCode(String placeOfSupplyCode) { this.placeOfSupplyCode = placeOfSupplyCode; }
    public BigDecimal getGstRate() { return gstRate; }
    public void setGstRate(BigDecimal gstRate) { this.gstRate = gstRate; }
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
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getIssuedBy() { return issuedBy; }
    public void setIssuedBy(String issuedBy) { this.issuedBy = issuedBy; }
    public LocalDateTime getIssuedAt() { return issuedAt; }
    public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
}
