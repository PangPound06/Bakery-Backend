package com.app.my_project.repository;

import com.app.my_project.entity.TableReservationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TableReservationRepository extends JpaRepository<TableReservationEntity, Long> {

    /** ลบการจองตามสถานะ (ใช้ลบที่จบแล้ว: completed / cancelled) — คืนจำนวนที่ลบ */
    @Transactional
    @Modifying
    @Query("delete from TableReservationEntity r where r.status in :statuses")
    int deleteByStatuses(@Param("statuses") Collection<String> statuses);

    /** เหมือน deleteByStatuses แต่เฉพาะสาขาเดียว (พนักงานประจำสาขา) */
    @Transactional
    @Modifying
    @Query("delete from TableReservationEntity r where r.status in :statuses and r.branchId = :branchId")
    int deleteByStatusesInBranch(@Param("statuses") Collection<String> statuses, @Param("branchId") Long branchId);

    /**
     * ลบการจองที่จบแล้วตามสถานะ ซึ่งเปลี่ยนสถานะก่อนเวลานี้ (แถวเก่าที่ไม่มี updatedAt ใช้ createdAt) — คืนจำนวนที่ลบ
     * ใช้กับงานลบอัตโนมัติ (FinishedRecordsCleaner)
     */
    @Modifying
    @Query("delete from TableReservationEntity r where r.status in :statuses"
            + " and coalesce(r.updatedAt, r.createdAt) < :before")
    int deleteByStatusesFinishedBefore(@Param("statuses") Collection<String> statuses,
            @Param("before") LocalDateTime before);

    // ดึงการจองทั้งหมดของ user
    List<TableReservationEntity> findByEmailOrderByReservationDateDescReservationTimeDesc(String email);

    // ดึงทุกการจอง (admin)
    List<TableReservationEntity> findAllByOrderByReservationDateDescReservationTimeDesc();

    // ดึงตาม reservationCode
    Optional<TableReservationEntity> findByReservationCode(String reservationCode);

    // ตรวจสอบว่าโต๊ะถูกจองแล้วในช่วงเวลานั้นหรือยัง (ไม่นับที่ถูก cancelled)
    @Query("""
        SELECT r FROM TableReservationEntity r
        WHERE r.branchId = :branchId
          AND r.tableNo = :tableNo
          AND r.reservationDate = :date
          AND r.reservationTime = :time
          AND r.status <> 'cancelled'
    """)
    List<TableReservationEntity> findConflicting(
            @Param("branchId") Long branchId,
            @Param("tableNo") String tableNo,
            @Param("date") LocalDate date,
            @Param("time") LocalTime time);

    // ดึงการจองตามวันที่ (admin: ดูตารางประจำวัน)
    List<TableReservationEntity> findByReservationDateOrderByReservationTimeAsc(LocalDate date);

    // ดึงการจองตามโต๊ะ + วันที่
    List<TableReservationEntity> findByBranchIdAndTableNoAndReservationDateOrderByReservationTimeAsc(
            Long branchId, String tableNo, LocalDate date);
}