package com.project2.ism.Repository;

import com.project2.ism.Model.Employee.ShiftMaster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShiftMasterRepository extends JpaRepository<ShiftMaster, Long> {

    Optional<ShiftMaster> findByCode(String code);

    boolean existsByCode(String code);

    List<ShiftMaster> findAllByOrderByNameAsc();

    List<ShiftMaster> findByActiveTrueOrderByNameAsc();
}
