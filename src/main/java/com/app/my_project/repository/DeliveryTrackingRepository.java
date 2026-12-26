package com.app.my_project.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.common.DeliveredTrip;
import com.app.my_project.entity.DeliveryTrackingEntity;

public interface DeliveryTrackingRepository extends JpaRepository<DeliveryTrackingEntity, Long> {

    /** เที่ยวที่ส่งสำเร็จตั้งแต่เวลานี้ เฉพาะที่มีเส้นทางบนถนนจริง (เส้นตรงสั้นกว่าทางที่วิ่งจริง) */
    @Query("""
            select new com.app.my_project.common.DeliveredTrip(t.routeDistanceM, t.startedAt, t.completedAt)
            from DeliveryTrackingEntity t
            where t.completedAt >= :since and t.routeSource = 'astar' and t.routeDistanceM is not null""")
    List<DeliveredTrip> findTripsCompletedSince(@Param("since") LocalDateTime since);

    /** ส่งสำเร็จก่อนเวลานี้ — คืนจำนวนที่ลบ */
    @Modifying
    @Query("delete from DeliveryTrackingEntity t where t.completedAt is not null and t.completedAt < :before")
    int deleteCompletedBefore(@Param("before") LocalDateTime before);

    /** เริ่มส่งก่อนเวลานี้แต่ไม่เคยกดส่งสำเร็จ (ค้าง/ถูกยกเลิกกลางทาง) — คืนจำนวนที่ลบ */
    @Modifying
    @Query("delete from DeliveryTrackingEntity t where t.completedAt is null and t.startedAt < :before")
    int deleteStaleBefore(@Param("before") LocalDateTime before);
}
