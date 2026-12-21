package com.project2.ism.Model.Chargeback;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A chargeback raised by a bank against a merchant's card transaction. Merchants and franchises do not raise
 * chargebacks; they only reply to the case. The money side is a lien (dispute hold) on the merchant wallet.
 */
@Entity
@Table(name = "chargeback_case", indexes = {
        @Index(name = "idx_chargeback_case_status", columnList = "status"),
        @Index(name = "idx_chargeback_case_merchant", columnList = "merchant_id"),
        @Index(name = "idx_chargeback_case_txn", columnList = "transaction_ref"),
        @Index(name = "idx_chargeback_case_follow_up", columnList = "follow_up_date")})
public class ChargebackCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** CB-000001: set from the id once the row is saved. */
    @Column(name = "case_number", unique = true, length = 20)
    private String caseNumber;

    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;

    /** The card transaction (VendorTransactions.transactionReferenceId) the bank disputes. */
    @Column(name = "transaction_ref", nullable = false, length = 100)
    private String transactionRef;

    @Column(name = "rrn", length = 50)
    private String rrn;

    @Column(name = "auth_code", length = 50)
    private String authCode;

    @Column(name = "card_last4", length = 8)
    private String cardLast4;

    @Column(name = "card_brand", length = 50)
    private String cardBrand;

    @Column(name = "transaction_date")
    private LocalDateTime transactionDate;

    @Column(name = "transaction_amount", precision = 38, scale = 2)
    private BigDecimal transactionAmount;

    @Column(name = "disputed_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal disputedAmount;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "reason", nullable = false, length = 40)
    private ChargebackReason reason;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "priority", nullable = false, length = 20)
    private ChargebackPriority priority = ChargebackPriority.MEDIUM;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 30)
    private ChargebackStatus status = ChargebackStatus.RAISED;

    /** Set when the case ends: WON, LOST or CANCELLED. */
    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "resolution", length = 20)
    private ChargebackResolution resolution;

    @Column(name = "bank_name", length = 150)
    private String bankName;

    /** The bank's own case number / ARN, as written in its notice. */
    @Column(name = "bank_reference", length = 100)
    private String bankReference;

    @Column(name = "bank_notice_date")
    private LocalDate bankNoticeDate;

    /** The bank gives no fixed reply time, so the admin sets their own follow-up date. */
    @Column(name = "follow_up_date")
    private LocalDate followUpDate;

    /** The amount currently held on the merchant wallet for this case; zero once released or debited. */
    @Column(name = "lien_amount", nullable = false, precision = 38, scale = 2)
    private BigDecimal lienAmount = BigDecimal.ZERO;

    @Column(name = "debited_amount", precision = 38, scale = 2)
    private BigDecimal debitedAmount;

    /** merchant_transaction_details.transaction_id of the debit made when the case was lost. */
    @Column(name = "debit_ledger_id")
    private Long debitLedgerId;

    @Column(name = "needs_admin_attention", nullable = false)
    private boolean needsAdminAttention = false;

    @Column(name = "merchant_last_seen_at")
    private LocalDateTime merchantLastSeenAt;

    @Column(name = "opened_by_name", length = 150)
    private String openedByName;

    @Column(name = "opened_by_email", length = 150)
    private String openedByEmail;

    @Column(name = "assigned_to_user_id")
    private Long assignedToUserId;

    @Column(name = "assigned_to_name", length = 150)
    private String assignedToName;

    /** Equals transactionRef while the case is open and is null afterwards: a unique column therefore allows only ONE open case per transaction. */
    @Column(name = "active_txn_key", unique = true, length = 100)
    private String activeTxnKey;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "closed_at")
    private LocalDateTime closedAt;

    @Version
    @Column(name = "version")
    private Long version;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCaseNumber() {
        return caseNumber;
    }

    public void setCaseNumber(String caseNumber) {
        this.caseNumber = caseNumber;
    }

    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public void setTransactionRef(String transactionRef) {
        this.transactionRef = transactionRef;
    }

    public String getRrn() {
        return rrn;
    }

    public void setRrn(String rrn) {
        this.rrn = rrn;
    }

    public String getAuthCode() {
        return authCode;
    }

    public void setAuthCode(String authCode) {
        this.authCode = authCode;
    }

    public String getCardLast4() {
        return cardLast4;
    }

    public void setCardLast4(String cardLast4) {
        this.cardLast4 = cardLast4;
    }

    public String getCardBrand() {
        return cardBrand;
    }

    public void setCardBrand(String cardBrand) {
        this.cardBrand = cardBrand;
    }

    public LocalDateTime getTransactionDate() {
        return transactionDate;
    }

    public void setTransactionDate(LocalDateTime transactionDate) {
        this.transactionDate = transactionDate;
    }

    public BigDecimal getTransactionAmount() {
        return transactionAmount;
    }

    public void setTransactionAmount(BigDecimal transactionAmount) {
        this.transactionAmount = transactionAmount;
    }

    public BigDecimal getDisputedAmount() {
        return disputedAmount;
    }

    public void setDisputedAmount(BigDecimal disputedAmount) {
        this.disputedAmount = disputedAmount;
    }

    public ChargebackReason getReason() {
        return reason;
    }

    public void setReason(ChargebackReason reason) {
        this.reason = reason;
    }

    public ChargebackPriority getPriority() {
        return priority;
    }

    public void setPriority(ChargebackPriority priority) {
        this.priority = priority;
    }

    public ChargebackStatus getStatus() {
        return status;
    }

    public void setStatus(ChargebackStatus status) {
        this.status = status;
    }

    public ChargebackResolution getResolution() {
        return resolution;
    }

    public void setResolution(ChargebackResolution resolution) {
        this.resolution = resolution;
    }

    public String getBankName() {
        return bankName;
    }

    public void setBankName(String bankName) {
        this.bankName = bankName;
    }

    public String getBankReference() {
        return bankReference;
    }

    public void setBankReference(String bankReference) {
        this.bankReference = bankReference;
    }

    public LocalDate getBankNoticeDate() {
        return bankNoticeDate;
    }

    public void setBankNoticeDate(LocalDate bankNoticeDate) {
        this.bankNoticeDate = bankNoticeDate;
    }

    public LocalDate getFollowUpDate() {
        return followUpDate;
    }

    public void setFollowUpDate(LocalDate followUpDate) {
        this.followUpDate = followUpDate;
    }

    public BigDecimal getLienAmount() {
        return lienAmount;
    }

    public void setLienAmount(BigDecimal lienAmount) {
        this.lienAmount = lienAmount;
    }

    public BigDecimal getDebitedAmount() {
        return debitedAmount;
    }

    public void setDebitedAmount(BigDecimal debitedAmount) {
        this.debitedAmount = debitedAmount;
    }

    public Long getDebitLedgerId() {
        return debitLedgerId;
    }

    public void setDebitLedgerId(Long debitLedgerId) {
        this.debitLedgerId = debitLedgerId;
    }

    public boolean isNeedsAdminAttention() {
        return needsAdminAttention;
    }

    public void setNeedsAdminAttention(boolean needsAdminAttention) {
        this.needsAdminAttention = needsAdminAttention;
    }

    public LocalDateTime getMerchantLastSeenAt() {
        return merchantLastSeenAt;
    }

    public void setMerchantLastSeenAt(LocalDateTime merchantLastSeenAt) {
        this.merchantLastSeenAt = merchantLastSeenAt;
    }

    public String getOpenedByName() {
        return openedByName;
    }

    public void setOpenedByName(String openedByName) {
        this.openedByName = openedByName;
    }

    public String getOpenedByEmail() {
        return openedByEmail;
    }

    public void setOpenedByEmail(String openedByEmail) {
        this.openedByEmail = openedByEmail;
    }

    public Long getAssignedToUserId() {
        return assignedToUserId;
    }

    public void setAssignedToUserId(Long assignedToUserId) {
        this.assignedToUserId = assignedToUserId;
    }

    public String getAssignedToName() {
        return assignedToName;
    }

    public void setAssignedToName(String assignedToName) {
        this.assignedToName = assignedToName;
    }

    public String getActiveTxnKey() {
        return activeTxnKey;
    }

    public void setActiveTxnKey(String activeTxnKey) {
        this.activeTxnKey = activeTxnKey;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public LocalDateTime getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(LocalDateTime resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public LocalDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(LocalDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }
}
