package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** Our company's details as they are printed on invoices. There is one row. */
@Entity
@Table(name = "invoice_settings")
public class InvoiceSettings {

    public static final long ID = 1L;

    @Id
    private Long id = ID;

    @Column(name = "legal_name")
    private String legalName;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "gstin")
    private String gstin;

    @Column(name = "sac_code")
    private String sacCode;

    /** The logo as a PNG data URL, or null. */
    @Column(name = "logo", length = 1_000_000)
    private String logo;

    @Column(name = "number_prefix")
    private String numberPrefix;

    @Column(name = "updated_by")
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }

    public String getLegalName() { return legalName; }
    public void setLegalName(String legalName) { this.legalName = legalName; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getGstin() { return gstin; }
    public void setGstin(String gstin) { this.gstin = gstin; }
    public String getSacCode() { return sacCode; }
    public void setSacCode(String sacCode) { this.sacCode = sacCode; }
    public String getLogo() { return logo; }
    public void setLogo(String logo) { this.logo = logo; }
    public String getNumberPrefix() { return numberPrefix; }
    public void setNumberPrefix(String numberPrefix) { this.numberPrefix = numberPrefix; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
