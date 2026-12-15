package com.project2.ism.Repository;

import com.project2.ism.Model.Employee.EmployeeProfile;
import com.project2.ism.Model.Employee.EmployeeStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EmployeeProfileRepository
        extends JpaRepository<EmployeeProfile, Long>, JpaSpecificationExecutor<EmployeeProfile> {

    Optional<EmployeeProfile> findByUserId(Long userId);

    Optional<EmployeeProfile> findByEmployeeCode(String employeeCode);

    boolean existsByUserId(Long userId);

    List<EmployeeProfile> findByDepartment_Id(Long departmentId);

    @Query("SELECT p.department.id, COUNT(p) FROM EmployeeProfile p GROUP BY p.department.id")
    List<Object[]> countByDepartment();

    long countByStatus(EmployeeStatus status);

    /** Highest running number used so far in the SCS-EMP-nnnnn employee codes (0 when none). */
    @Query("SELECT COALESCE(MAX(CAST(SUBSTRING(p.employeeCode, 9) AS integer)), 0) FROM EmployeeProfile p")
    int highestEmployeeNumber();
}
