package com.project2.ism.Model.Employee;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * The employee side of an admin login. The login itself stays in users (role ADMIN); this row adds the employee
 * code, department, designation, shift and status.
 *
 * Permissions: the final set is (department default permissions - removedPermissions) + extraPermissions, all as
 * permission names separated by "|".
 */
@Entity
@Table(name = "employee_profile", indexes = {@Index(name = "idx_employee_department", columnList = "department_id"), @Index(name = "idx_employee_status", columnList = "status")})
public class EmployeeProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** users.id of the login account. */
    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "employee_code", nullable = false, unique = true, length = 30)
    private String employeeCode;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "email", nullable = false, length = 150)
    private String email;

    @Column(name = "mobile_number", length = 15)
    private String mobileNumber;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private DepartmentMaster department;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "shift_id", nullable = false)
    private ShiftMaster shift;

    @Column(name = "designation", length = 100)
    private String designation;

    @Column(name = "joining_date", nullable = false)
    private LocalDate joiningDate;

    @Column(name = "exit_date")
    private LocalDate exitDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private EmployeeStatus status = EmployeeStatus.ACTIVE;

    /** Comma separated java.time.DayOfWeek names, for example "SUNDAY". Empty = no weekly off. */
    @Column(name = "weekly_off", length = 100)
    private String weeklyOff = "SUNDAY";

    @Column(name = "extra_permissions", length = 4000)
    private String extraPermissions;

    @Column(name = "removed_permissions", length = 4000)
    private String removedPermissions;

    @CreationTimestamp
    @Column(name = "created_on", nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @UpdateTimestamp
    @Column(name = "last_edited_on")
    private LocalDateTime lastEditedOn;

    @Column(name = "edited_by", length = 150)
    private String editedBy;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getEmployeeCode() { return employeeCode; }
    public void setEmployeeCode(String employeeCode) { this.employeeCode = employeeCode; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getMobileNumber() { return mobileNumber; }
    public void setMobileNumber(String mobileNumber) { this.mobileNumber = mobileNumber; }

    public DepartmentMaster getDepartment() { return department; }
    public void setDepartment(DepartmentMaster department) { this.department = department; }

    public ShiftMaster getShift() { return shift; }
    public void setShift(ShiftMaster shift) { this.shift = shift; }

    public String getDesignation() { return designation; }
    public void setDesignation(String designation) { this.designation = designation; }

    public LocalDate getJoiningDate() { return joiningDate; }
    public void setJoiningDate(LocalDate joiningDate) { this.joiningDate = joiningDate; }

    public LocalDate getExitDate() { return exitDate; }
    public void setExitDate(LocalDate exitDate) { this.exitDate = exitDate; }

    public EmployeeStatus getStatus() { return status; }
    public void setStatus(EmployeeStatus status) { this.status = status; }

    public String getWeeklyOff() { return weeklyOff; }
    public void setWeeklyOff(String weeklyOff) { this.weeklyOff = weeklyOff; }

    public String getExtraPermissions() { return extraPermissions; }
    public void setExtraPermissions(String extraPermissions) { this.extraPermissions = extraPermissions; }

    public String getRemovedPermissions() { return removedPermissions; }
    public void setRemovedPermissions(String removedPermissions) { this.removedPermissions = removedPermissions; }

    public LocalDateTime getCreatedOn() { return createdOn; }
    public void setCreatedOn(LocalDateTime createdOn) { this.createdOn = createdOn; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getLastEditedOn() { return lastEditedOn; }
    public void setLastEditedOn(LocalDateTime lastEditedOn) { this.lastEditedOn = lastEditedOn; }

    public String getEditedBy() { return editedBy; }
    public void setEditedBy(String editedBy) { this.editedBy = editedBy; }

}
