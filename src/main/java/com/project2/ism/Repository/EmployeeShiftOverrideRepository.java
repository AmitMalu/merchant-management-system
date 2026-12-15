package com.project2.ism.Repository;

import com.project2.ism.Model.Employee.EmployeeShiftOverride;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface EmployeeShiftOverrideRepository extends JpaRepository<EmployeeShiftOverride, Long> {

    List<EmployeeShiftOverride> findByEmployeeIdAndOverrideDate(Long employeeId, LocalDate overrideDate);

    List<EmployeeShiftOverride> findTop20ByEmployeeIdOrderByOverrideDateDescIdDesc(Long employeeId);
}
