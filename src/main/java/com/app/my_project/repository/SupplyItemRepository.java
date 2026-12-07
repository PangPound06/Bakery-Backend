package com.app.my_project.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import com.app.my_project.entity.SupplyItemEntity;

public interface SupplyItemRepository extends JpaRepository<SupplyItemEntity, Long> {

    List<SupplyItemEntity> findAllByOrderByNameAsc();

    boolean existsByNameIgnoreCaseAndUnit(String name, String unit);

    boolean existsByNameIgnoreCaseAndUnitAndIdNot(String name, String unit, Long id);
}
