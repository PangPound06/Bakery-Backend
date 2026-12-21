package com.app.my_project.repository;

import com.app.my_project.entity.DineInOrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;

public interface DineInOrderRepository extends JpaRepository<DineInOrderEntity, Long> {

    /**
     * รอบที่จบแล้วก่อนเวลา :before (ตาราง tb_dinein_orders ชื่อแฝง d)
     * - ยกเลิก และสร้างก่อนเวลานั้น
     * - บิลของโต๊ะจ่ายแล้ว และบิลออกก่อนเวลานั้น — รอบที่ครัวทำเสร็จแต่ยังไม่จ่ายไม่นับ (ลูกค้ายังนั่งอยู่)
     */
    String FINISHED_BEFORE = "(d.order_status = 'cancelled' and d.created_at < :before)"
            + " or (d.payment_status = 'paid' and exists (select 1 from tb_orders o"
            + " where o.id = d.bill_order_id and o.created_at < :before))";

    /** ลบรอบที่จบแล้ว (ลบรายการด้วย DineInOrderItemRepository.deleteItemsOfFinishedBefore ก่อน) — คืนจำนวนที่ลบ */
    @Modifying
    @Query(value = "delete from tb_dinein_orders d where " + FINISHED_BEFORE, nativeQuery = true)
    int deleteFinishedBefore(@Param("before") LocalDateTime before);

    List<DineInOrderEntity> findByEmailOrderByCreatedAtDesc(String email);
    List<DineInOrderEntity> findAllByOrderByCreatedAtDesc();

    // filter ตาม email + tableNo + เฉพาะหลังเวลาที่กำหนด
    List<DineInOrderEntity> findByEmailAndTableNoAndCreatedAtAfterOrderByCreatedAtDesc(
        String email, String tableNo, LocalDateTime after);
}