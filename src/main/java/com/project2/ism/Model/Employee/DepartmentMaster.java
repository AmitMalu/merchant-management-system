package com.project2.ism.Model.Employee;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A department an employee can belong to (Operations, Accounts, KYC, Sales, ...). Departments live in the database so
 * a new one (for example Risk for chargebacks) needs no code change.
 *
 * defaultPermissions is the starting set of admin permission NAMES (the same names the admin sidebar uses, separated
 * by "|") that every employee of the department receives.
 */
@Entity
@Table(name = "department_master")
public class DepartmentMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "default_permissions", length = 4000)
    private String defaultPermissions;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "department_scope", joinColumns = @JoinColumn(name = "department_id"))
    @Column(name = "scope", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private Set<DepartmentScopeType> scopes = new LinkedHashSet<>();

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

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getDefaultPermissions() { return defaultPermissions; }
    public void setDefaultPermissions(String defaultPermissions) { this.defaultPermissions = defaultPermissions; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Set<DepartmentScopeType> getScopes() { return scopes; }
    public void setScopes(Set<DepartmentScopeType> scopes) { this.scopes = scopes; }

    public LocalDateTime getCreatedOn() { return createdOn; }
    public void setCreatedOn(LocalDateTime createdOn) { this.createdOn = createdOn; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getLastEditedOn() { return lastEditedOn; }
    public void setLastEditedOn(LocalDateTime lastEditedOn) { this.lastEditedOn = lastEditedOn; }

    public String getEditedBy() { return editedBy; }
    public void setEditedBy(String editedBy) { this.editedBy = editedBy; }

}
