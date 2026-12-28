package com.project2.ism.Model.Payout;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * A saved bank as registered with a payout vendor that wants beneficiaries registered before it pays them
 * (today: Nixasoft). Only an ACTIVE one can be paid through that vendor.
 */
@Entity
@Table(name = "vendor_beneficiaries",
        uniqueConstraints = @UniqueConstraint(name = "uk_vendor_beneficiary",
                columnNames = {"vendor_id", "payout_bank_id"}),
        indexes = @Index(name = "idx_vendor_beneficiary_due", columnList = "vendor_id, status, next_check_at"))
public class VendorBeneficiary {

    public enum Status {
        /** Not at the vendor yet; will be sent. */
        NOT_SENT,
        /** Being sent right now. */
        SENDING,
        /** It may or may not have reached the vendor: they will be asked. */
        UNKNOWN,
        /** The vendor has it and has not activated it yet. */
        PENDING,
        ACTIVE,
        /** The vendor refused it. */
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Column(name = "payout_bank_id", nullable = false)
    private Long payoutBankId;

    /** Our code for this beneficiary at the vendor. */
    @Column(name = "bene_code", nullable = false, length = 30)
    private String beneCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, columnDefinition = "varchar(20)")
    private Status status = Status.NOT_SENT;

    /** The vendor's own status words, as they sent them. */
    @Column(name = "vendor_status", length = 100)
    private String vendorStatus;

    @Column(name = "message", length = 500)
    private String message;

    /** What was registered: a payout must send the same. */
    @Column(name = "email", length = 100)
    private String email;

    @Column(name = "mobile_number", length = 15)
    private String mobileNumber;

    @Column(name = "request_id", length = 100)
    private String requestId;

    /** Registrations that may have reached the vendor. */
    @Column(name = "sends", nullable = false)
    private int sends;

    /** Tries since the status last changed: decides how long to wait for the next one. */
    @Column(name = "checks", nullable = false)
    private int checks;

    @Column(name = "next_check_at", nullable = false)
    private LocalDateTime nextCheckAt = LocalDateTime.now();

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    /** True when the vendor has, or may have, the email and mobile of this registration. */
    public boolean holdsContact() {
        return status != Status.NOT_SENT && status != Status.FAILED;
    }

    public Long getId() { return id; }
    public Long getVendorId() { return vendorId; }
    public void setVendorId(Long vendorId) { this.vendorId = vendorId; }
    public Long getPayoutBankId() { return payoutBankId; }
    public void setPayoutBankId(Long payoutBankId) { this.payoutBankId = payoutBankId; }
    public String getBeneCode() { return beneCode; }
    public void setBeneCode(String beneCode) { this.beneCode = beneCode; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getVendorStatus() { return vendorStatus; }
    public void setVendorStatus(String vendorStatus) { this.vendorStatus = cut(vendorStatus, 100); }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = cut(message, 500); }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getMobileNumber() { return mobileNumber; }
    public void setMobileNumber(String mobileNumber) { this.mobileNumber = mobileNumber; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public int getSends() { return sends; }
    public void setSends(int sends) { this.sends = sends; }
    public int getChecks() { return checks; }
    public void setChecks(int checks) { this.checks = checks; }
    public LocalDateTime getNextCheckAt() { return nextCheckAt; }
    public void setNextCheckAt(LocalDateTime nextCheckAt) { this.nextCheckAt = nextCheckAt; }
    public LocalDateTime getActivatedAt() { return activatedAt; }
    public void setActivatedAt(LocalDateTime activatedAt) { this.activatedAt = activatedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    private static String cut(String s, int max) {
        return s != null && s.length() > max ? s.substring(0, max) : s;
    }
}
