package com.app.my_project.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import com.app.my_project.entity.PurchaseOrderEntity;

/** ทุก query ที่ส่ง PO ออกไปโหลดรายการมาด้วย (open-in-view ปิดอยู่) */
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrderEntity, Long> {

    @EntityGraph(attributePaths = "lines")
    List<PurchaseOrderEntity> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = "lines")
    List<PurchaseOrderEntity> findBySupplierIdOrderByCreatedAtDesc(Long supplierId);

    @EntityGraph(attributePaths = "lines")
    List<PurchaseOrderEntity> findByCreatedAtBetweenOrderByCreatedAtAsc(LocalDateTime from, LocalDateTime to);

    @EntityGraph(attributePaths = "lines")
    Optional<PurchaseOrderEntity> findWithLinesById(Long id);

    /** ใช้ตอนลบ Supplier (ลบ PO ตาม — รายการลบตามด้วย cascade) */
    List<PurchaseOrderEntity> findBySupplierId(Long supplierId);

    long countByPoCodeStartingWith(String prefix);

    boolean existsByPoCode(String poCode);
}
