package com.project2.ism.Model.Employee;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * A one-day permission for an employee to log in outside the normal shift (or on a weekly off).
 * When both times are empty the whole day is allowed.
 */
@Entity
@Table(name = "employee_shift_override", indexes = {@Index(name = "idx_shift_override_employee_date", columnList = "employee_id, override_date")})
public class EmployeeShiftOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "override_date", nullable = false)
    private LocalDate overrideDate;

    @Column(name = "allowed_from")
    private LocalTime allowedFrom;

    @Column(name = "allowed_to")
    private LocalTime allowedTo;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "granted_by", length = 150)
    private String grantedBy;

    @CreationTimestamp
    @Column(name = "created_on", nullable = false, updatable = false)
    private LocalDateTime createdOn;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getEmployeeId() { return employeeId; }
    public void setEmployeeId(Long employeeId) { this.employeeId = employeeId; }

    public LocalDate getOverrideDate() { return overrideDate; }
    public void setOverrideDate(LocalDate overrideDate) { this.overrideDate = overrideDate; }

    public LocalTime getAllowedFrom() { return allowedFrom; }
    public void setAllowedFrom(LocalTime allowedFrom) { this.allowedFrom = allowedFrom; }

    public LocalTime getAllowedTo() { return allowedTo; }
    public void setAllowedTo(LocalTime allowedTo) { this.allowedTo = allowedTo; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getGrantedBy() { return grantedBy; }
    public void setGrantedBy(String grantedBy) { this.grantedBy = grantedBy; }

    public LocalDateTime getCreatedOn() { return createdOn; }
    public void setCreatedOn(LocalDateTime createdOn) { this.createdOn = createdOn; }

}
