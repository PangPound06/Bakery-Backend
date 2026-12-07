package com.app.my_project.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import com.app.my_project.entity.DeliveryTrackingEntity;

public interface DeliveryTrackingRepository extends JpaRepository<DeliveryTrackingEntity, Long> {

    /** ส่งสำเร็จก่อนเวลานี้ — คืนจำนวนที่ลบ */
    @Modifying
    @Query("delete from DeliveryTrackingEntity t where t.completedAt is not null and t.completedAt < :before")
    int deleteCompletedBefore(@Param("before") LocalDateTime before);

    /** เริ่มส่งก่อนเวลานี้แต่ไม่เคยกดส่งสำเร็จ (ค้าง/ถูกยกเลิกกลางทาง) — คืนจำนวนที่ลบ */
    @Modifying
    @Query("delete from DeliveryTrackingEntity t where t.completedAt is null and t.startedAt < :before")
    int deleteStaleBefore(@Param("before") LocalDateTime before);
}
