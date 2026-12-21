package com.project2.ism.Model.Chargeback;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A proof file kept with a case. Files cannot be deleted or replaced once added; a correction is a new file.
 */
@Entity
@Table(name = "chargeback_attachment", indexes = {
        @Index(name = "idx_chargeback_attachment_case", columnList = "case_id")})
public class ChargebackAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "event_id")
    private Long eventId;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "category", nullable = false, length = 30)
    private ChargebackFileCategory category;

    @Column(name = "original_name", nullable = false, length = 200)
    private String originalName;

    /** Path under chargeback.storage-dir, never a path the client sent. */
    @Column(name = "stored_path", nullable = false, length = 300)
    private String storedPath;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(name = "size_bytes")
    private long sizeBytes = 0;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "uploaded_by_type", nullable = false, length = 20)
    private ChargebackActor uploadedByType;

    @Column(name = "uploaded_by_name", length = 150)
    private String uploadedByName;

    @Column(name = "visible_to_merchant", nullable = false)
    private boolean visibleToMerchant = false;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCaseId() {
        return caseId;
    }

    public void setCaseId(Long caseId) {
        this.caseId = caseId;
    }

    public Long getEventId() {
        return eventId;
    }

    public void setEventId(Long eventId) {
        this.eventId = eventId;
    }

    public ChargebackFileCategory getCategory() {
        return category;
    }

    public void setCategory(ChargebackFileCategory category) {
        this.category = category;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getStoredPath() {
        return storedPath;
    }

    public void setStoredPath(String storedPath) {
        this.storedPath = storedPath;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }

    public ChargebackActor getUploadedByType() {
        return uploadedByType;
    }

    public void setUploadedByType(ChargebackActor uploadedByType) {
        this.uploadedByType = uploadedByType;
    }

    public String getUploadedByName() {
        return uploadedByName;
    }

    public void setUploadedByName(String uploadedByName) {
        this.uploadedByName = uploadedByName;
    }

    public boolean isVisibleToMerchant() {
        return visibleToMerchant;
    }

    public void setVisibleToMerchant(boolean visibleToMerchant) {
        this.visibleToMerchant = visibleToMerchant;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
