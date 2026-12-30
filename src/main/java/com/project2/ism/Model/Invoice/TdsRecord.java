package com.project2.ism.Model.Invoice;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * What the admin recorded for the TDS on one franchise's commission of one month: that it was deducted, and later the
 * certificate. It is a record only: no wallet is touched. The amounts are kept as they were when recorded.
 */
@Entity
@Table(name = "tds_records", uniqueConstraints = @UniqueConstraint(name = "uk_tds_franchise_period",
        columnNames = {"franchise_id", "period"}))
public class TdsRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "franchise_id", nullable = false)
    private Long franchiseId;

    @Column(name = "period", nullable = false, length = 7)
    private String period;

    @Column(name = "commission", nullable = false, precision = 19, scale = 2)
    private BigDecimal commission;

    @Column(name = "rate", nullable = false, precision = 9, scale = 2)
    private BigDecimal rate;

    @Column(name = "tds_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal tdsAmount;

    @Column(name = "deducted_on", nullable = false)
    private LocalDate deductedOn;

    @Column(name = "reference", length = 100)
    private String reference;

    @Column(name = "certificate_number", length = 40)
    private String certificateNumber;

    @Column(name = "certificate_path")
    private String certificatePath;

    @Column(name = "marked_by")
    private String markedBy;

    @Column(name = "marked_at")
    private LocalDateTime markedAt;

    @Column(name = "certificate_by")
    private String certificateBy;

    @Column(name = "certificate_at")
    private LocalDateTime certificateAt;

    public Long getId() { return id; }

    public Long getFranchiseId() { return franchiseId; }
    public void setFranchiseId(Long franchiseId) { this.franchiseId = franchiseId; }

    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }

    public BigDecimal getCommission() { return commission; }
    public void setCommission(BigDecimal commission) { this.commission = commission; }

    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate) { this.rate = rate; }

    public BigDecimal getTdsAmount() { return tdsAmount; }
    public void setTdsAmount(BigDecimal tdsAmount) { this.tdsAmount = tdsAmount; }

    public LocalDate getDeductedOn() { return deductedOn; }
    public void setDeductedOn(LocalDate deductedOn) { this.deductedOn = deductedOn; }

    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }

    public String getCertificateNumber() { return certificateNumber; }
    public void setCertificateNumber(String certificateNumber) { this.certificateNumber = certificateNumber; }

    public String getCertificatePath() { return certificatePath; }
    public void setCertificatePath(String certificatePath) { this.certificatePath = certificatePath; }

    public String getMarkedBy() { return markedBy; }
    public void setMarkedBy(String markedBy) { this.markedBy = markedBy; }

    public LocalDateTime getMarkedAt() { return markedAt; }
    public void setMarkedAt(LocalDateTime markedAt) { this.markedAt = markedAt; }

    public String getCertificateBy() { return certificateBy; }
    public void setCertificateBy(String certificateBy) { this.certificateBy = certificateBy; }

    public LocalDateTime getCertificateAt() { return certificateAt; }
    public void setCertificateAt(LocalDateTime certificateAt) { this.certificateAt = certificateAt; }
}
