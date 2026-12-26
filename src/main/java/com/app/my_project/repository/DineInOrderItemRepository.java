package com.app.my_project.repository;

import com.app.my_project.entity.DineInOrderItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface DineInOrderItemRepository extends JpaRepository<DineInOrderItemEntity, Long> {
    List<DineInOrderItemEntity> findByOrderId(Long orderId);

    List<DineInOrderItemEntity> findByOrderIdIn(List<Long> orderIds);

    /** รายการอาหารของรอบที่จบแล้ว (เงื่อนไขเดียวกับ DineInOrderRepository.deleteFinishedBefore) — ลบก่อนตัวรอบ */
    @Modifying
    @Query(value = "delete from tb_dinein_order_items where order_id in (select d.id from tb_dinein_orders d where "
            + DineInOrderRepository.FINISHED_BEFORE + ")", nativeQuery = true)
    int deleteItemsOfFinishedBefore(@Param("before") LocalDateTime before);
}
