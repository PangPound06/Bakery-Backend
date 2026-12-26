package com.app.my_project.repository;

import com.app.my_project.entity.OrderEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<OrderEntity, Long>, JpaSpecificationExecutor<OrderEntity> {

    // ✅ ใช้ email แทน userId
    List<OrderEntity> findByEmailOrderByCreatedAtDesc(String email);

    List<OrderEntity> findAllByOrderByCreatedAtDesc();

    // ✅ Paginated versions — สำหรับ list endpoints ที่อาจมีข้อมูลจำนวนมาก
    Page<OrderEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<OrderEntity> findByEmailOrderByCreatedAtDesc(String email, Pageable pageable);

    Page<OrderEntity> findByEmailAndOrderTypeOrderByCreatedAtDesc(String email, String orderType, Pageable pageable);

    List<OrderEntity> findByOrderStatus(String orderStatus);

    List<OrderEntity> findByPaymentStatus(String paymentStatus);

    Optional<OrderEntity> findByOrdCode(String ordCode);

    /** งานจัดส่ง: order ออนไลน์ที่จ่ายแล้วในสถานะที่กำหนด เรียงเก่าก่อน */
    List<OrderEntity> findByOrderTypeAndPaymentStatusAndOrderStatusInOrderByCreatedAtAsc(
            String orderType, String paymentStatus, java.util.Collection<String> orderStatuses);

    /** order ของ user ตามสถานะการจ่ายเงิน */
    List<OrderEntity> findByEmailAndPaymentStatus(String email, String paymentStatus);

    /** order ที่ค้างสถานะนี้ของวิธีชำระเงินเหล่านี้ และสร้างก่อนเวลาที่กำหนด — ใช้เก็บกวาด order ที่ถูกทิ้งไว้ */
    List<OrderEntity> findByPaymentStatusAndPaymentMethodInAndCreatedAtBefore(
            String paymentStatus, Collection<String> paymentMethods, LocalDateTime createdBefore);

    /** สลิป (payment_id) นี้ถูกใช้กับ order อื่นแล้วหรือยัง */
    boolean existsByPaymentIdAndIdNot(String paymentId, Long id);

    void deleteByEmail(String email);

    // ── สาขา: แก้คอลัมน์เดียว ไม่เซฟทั้งแถว — กันทับสถานะการจ่ายเงินที่ webhook เพิ่งเขียน ──

    @Transactional
    @Modifying
    @Query("update OrderEntity o set o.branchId = :branchId where o.id = :id")
    int assignBranch(@Param("id") Long id, @Param("branchId") Long branchId);

    /**
     * ย้ายสาขาเฉพาะตอนที่ยังอยู่ในสถานะที่ย้ายได้ และยังเป็นของสาขาเดิม (from, -1 = ไม่ระบุสาขา)
     * คืน 0 ถ้าสถานะเปลี่ยนไปแล้วหรือมีคนย้ายไปก่อน — กันย้ายสต็อกซ้ำสองรอบ
     */
    @Transactional
    @Modifying
    @Query("update OrderEntity o set o.branchId = :branchId "
            + "where o.id = :id and coalesce(o.branchId, -1L) = :from "
            + "and o.paymentStatus = :paymentStatus and o.orderStatus in :statuses")
    int moveBranch(@Param("id") Long id, @Param("from") Long from, @Param("branchId") Long branchId,
            @Param("paymentStatus") String paymentStatus, @Param("statuses") Collection<String> statuses);
}