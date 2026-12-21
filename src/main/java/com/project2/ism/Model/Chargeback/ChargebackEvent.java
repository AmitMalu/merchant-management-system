package com.project2.ism.Model.Chargeback;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * One entry on the timeline of a case. Entries are only ever added, never changed or deleted.
 */
@Entity
@Table(name = "chargeback_event", indexes = {
        @Index(name = "idx_chargeback_event_case", columnList = "case_id")})
public class ChargebackEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "event_type", nullable = false, length = 30)
    private ChargebackEventType eventType;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "actor_type", nullable = false, length = 20)
    private ChargebackActor actorType;

    @Column(name = "actor_name", length = 150)
    private String actorName;

    @Column(name = "message", length = 4000)
    private String message;

    /** False for internal notes and the email to the bank: the merchant never sees those. */
    @Column(name = "visible_to_merchant", nullable = false)
    private boolean visibleToMerchant = false;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "from_status", length = 30)
    private ChargebackStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(name = "to_status", length = 30)
    private ChargebackStatus toStatus;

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

    public ChargebackEventType getEventType() {
        return eventType;
    }

    public void setEventType(ChargebackEventType eventType) {
        this.eventType = eventType;
    }

    public ChargebackActor getActorType() {
        return actorType;
    }

    public void setActorType(ChargebackActor actorType) {
        this.actorType = actorType;
    }

    public String getActorName() {
        return actorName;
    }

    public void setActorName(String actorName) {
        this.actorName = actorName;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public boolean isVisibleToMerchant() {
        return visibleToMerchant;
    }

    public void setVisibleToMerchant(boolean visibleToMerchant) {
        this.visibleToMerchant = visibleToMerchant;
    }

    public ChargebackStatus getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(ChargebackStatus fromStatus) {
        this.fromStatus = fromStatus;
    }

    public ChargebackStatus getToStatus() {
        return toStatus;
    }

    public void setToStatus(ChargebackStatus toStatus) {
        this.toStatus = toStatus;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
