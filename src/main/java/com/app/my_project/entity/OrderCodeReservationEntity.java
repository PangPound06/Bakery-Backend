package com.app.my_project.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * เลข order ที่ลูกค้าได้ไปแล้วแต่ยังสั่งซื้อไม่สำเร็จ (รอบจ่ายเงินถูกยกเลิก/หมดเวลา แถว order ถูกลบไปแล้ว)
 *
 * รอบจ่ายเงินถัดไปของลูกค้าคนเดิม (ช่องทางเดิม) ได้เลขนี้กลับไป — เลข order เปลี่ยนเมื่อสั่งซื้อสำเร็จเท่านั้น
 * ดู BUSINESS_RULES.md ข้อ "เลข order" และ OrderCodeService
 *
 * คอลัมน์สร้างจาก db/2026-11-order-code-reservation.sql (ddl-auto=none)
 */
@Entity
@Table(name = "tb_order_code_reservation")
public class OrderCodeReservationEntity {

    /** email + "|" + orderType — ลูกค้าหนึ่งคนจองได้หนึ่งเลขต่อช่องทาง */
    @Id
    @Column(name = "reservation_key", length = 320)
    private String key;

    @Column(name = "email", nullable = false)
    private String email;

    /** online / dine-in (tb_orders.order_type) */
    @Column(name = "order_type", nullable = false, length = 20)
    private String orderType;

    @Column(name = "ord_code", nullable = false, unique = true, length = 50)
    private String ordCode;

    @Column(name = "reserved_at", nullable = false)
    private LocalDateTime reservedAt;

    public static String keyOf(String email, String orderType) {
        return email + "|" + orderType;
    }

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }

    public String getOrdCode() { return ordCode; }
    public void setOrdCode(String ordCode) { this.ordCode = ordCode; }

    public LocalDateTime getReservedAt() { return reservedAt; }
    public void setReservedAt(LocalDateTime reservedAt) { this.reservedAt = reservedAt; }
}
