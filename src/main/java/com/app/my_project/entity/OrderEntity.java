package com.app.my_project.entity;

import com.app.my_project.service.StatusChangeListener;
import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * เพิ่มจากเดิม:
 *  - @Index บนคอลัมน์ที่ query บ่อย:
 *    - email (findByEmailOrderByCreatedAtDesc)
 *    - created_at (sort)
 *    - order_status (filter)
 *    - payment_status (filter)
 *    - ord_code (search) — แม้จะ unique อยู่แล้วก็ดีที่จะมี index ชัดเจน
 *  ช่วยให้ query เร็วขึ้นมากเมื่อตารางใหญ่
 */
@Entity
@EntityListeners(StatusChangeListener.class) // แจ้งเตือนลูกค้าเมื่อสถานะเปลี่ยน
@Table(name = "tb_orders", indexes = {
        @Index(name = "idx_orders_email", columnList = "email"),
        @Index(name = "idx_orders_created_at", columnList = "created_at"),
        @Index(name = "idx_orders_order_status", columnList = "order_status"),
        @Index(name = "idx_orders_payment_status", columnList = "payment_status"),
        @Index(name = "idx_orders_ord_code", columnList = "ordCode"),
        @Index(name = "idx_orders_branch_id", columnList = "branch_id")
})
public class OrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(unique = true)
    private String ordCode;

    private Double subtotal;
    private Double shipping;
    private Double total;

    @Column(name = "payment_method")
    private String paymentMethod;

    @Column(name = "payment_status")
    private String paymentStatus;

    @Column(name = "payment_id")
    private String paymentId;

    @Column(name = "slip_image")
    private String slipImage;

    @Column(name = "order_status")
    private String orderStatus;

    /**
     * บิลหน้าร้านเป็น alacarte หรือ buffet
     *
     * เดิมแยกด้วยการค้นคำว่า "Buffet" ใน note ซึ่งเป็นช่องข้อความอิสระ
     * แอดมินพิมพ์คำนี้ลงบิลธรรมดาเมื่อไหร่ รายงานจะนับผิดทันที
     */
    @Column(name = "dine_type")
    private String dineType;

    /** จำนวนคนของบิลบุฟเฟต์ */
    @Column(name = "buffet_pax")
    private Integer buffetPax;

    /**
     * ราคาบุฟเฟต์ต่อหัว ณ วันที่ขาย
     *
     * ต้องเก็บไว้ ไม่งั้นพอร้านขึ้นราคา บิลเก่าจะย้อนกลับไปคิดจำนวนคนไม่ได้อีก
     */
    @Column(name = "buffet_price_per_person")
    private Double buffetPricePerPerson;

    @Column(name = "order_type")
    private String orderType;

    @Column(name = "receiver_name")
    private String receiverName;

    @Column(name = "receiver_phone")
    private String receiverPhone;

    @Column(name = "receiver_address", columnDefinition = "TEXT")
    private String receiverAddress;

    private String note;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "card_name")
    private String cardName;

    @Column(name = "card_last4", length = 4)
    private String cardLast4;

    // ═══ Stripe ═══
    // เก็บไว้เพื่อ (1) หา order กลับจาก webhook (2) ตามรอยใน Stripe Dashboard
    // คอลัมน์สร้างจาก db/stripe-migration.sql (ddl-auto=none)
    @Column(name = "stripe_payment_intent_id")
    private String stripePaymentIntentId;

    // ═══ การรับสินค้า (ออนไลน์) — คอลัมน์สร้างจาก db/2026-11-online-receive-time.sql ═══

    /** delivery / pickup (common.Fulfillment) — null = order เก่า ถือเป็นจัดส่ง */
    @Column(name = "fulfillment", length = 20)
    private String fulfillment;

    /** เวลาที่ลูกค้าเลือกรับ/ให้ส่ง — null = เร็วที่สุด */
    @Column(name = "receive_at")
    private LocalDateTime receiveAt;

    /** สาขาที่มารับ (เฉพาะ pickup) — ชื่อสาขาถูกคัดลอกไว้ใน receiverAddress ด้วยเผื่อสาขาถูกแก้/ลบ */
    @Column(name = "pickup_branch_id")
    private Long pickupBranchId;

    /**
     * สาขาที่รับผิดชอบ order นี้ (db/2026-12-order-branch.sql) — null = ไม่ระบุสาขา (บิลทานที่ร้าน / order เก่า)
     * มารับที่ร้าน = สาขาที่เลือก · จัดส่ง = สาขาที่ใกล้หมุดที่สุดตอนสั่ง (ย้ายได้) · POS = สาขาของพนักงานที่ขาย
     */
    @Column(name = "branch_id")
    private Long branchId;

    // ═══ ปลายทางจัดส่ง — ลูกค้าปักหมุดตอนสั่งซื้อ (db/2026-12-delivery-tracking.sql) · order เก่า/รับที่ร้าน = null ═══
    @Column(name = "delivery_lat")
    private Double deliveryLat;

    @Column(name = "delivery_lng")
    private Double deliveryLng;

    // ===== Getters and Setters =====
    public String getFulfillment() { return fulfillment; }
    public void setFulfillment(String fulfillment) { this.fulfillment = fulfillment; }

    public LocalDateTime getReceiveAt() { return receiveAt; }
    public void setReceiveAt(LocalDateTime receiveAt) { this.receiveAt = receiveAt; }

    public Long getPickupBranchId() { return pickupBranchId; }
    public void setPickupBranchId(Long pickupBranchId) { this.pickupBranchId = pickupBranchId; }

    public Long getBranchId() { return branchId; }
    public void setBranchId(Long branchId) { this.branchId = branchId; }

    public Double getDeliveryLat() { return deliveryLat; }
    public void setDeliveryLat(Double deliveryLat) { this.deliveryLat = deliveryLat; }

    public Double getDeliveryLng() { return deliveryLng; }
    public void setDeliveryLng(Double deliveryLng) { this.deliveryLng = deliveryLng; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getOrdCode() { return ordCode; }
    public void setOrdCode(String ordCode) { this.ordCode = ordCode; }

    public Double getSubtotal() { return subtotal; }
    public void setSubtotal(Double subtotal) { this.subtotal = subtotal; }

    public Double getShipping() { return shipping; }
    public void setShipping(Double shipping) { this.shipping = shipping; }

    public Double getTotal() { return total; }
    public void setTotal(Double total) { this.total = total; }

    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }

    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }

    public String getPaymentId() { return paymentId; }
    public void setPaymentId(String paymentId) { this.paymentId = paymentId; }

    public String getSlipImage() { return slipImage; }
    public void setSlipImage(String slipImage) { this.slipImage = slipImage; }

    public String getOrderStatus() { return orderStatus; }
    public void setOrderStatus(String orderStatus) { this.orderStatus = orderStatus; }

    public String getOrderType() { return orderType; }
    public void setOrderType(String orderType) { this.orderType = orderType; }

    public String getDineType() { return dineType; }
    public void setDineType(String dineType) { this.dineType = dineType; }

    public Integer getBuffetPax() { return buffetPax; }
    public void setBuffetPax(Integer buffetPax) { this.buffetPax = buffetPax; }

    public Double getBuffetPricePerPerson() { return buffetPricePerPerson; }
    public void setBuffetPricePerPerson(Double v) { this.buffetPricePerPerson = v; }

    public String getReceiverName() { return receiverName; }
    public void setReceiverName(String receiverName) { this.receiverName = receiverName; }

    public String getReceiverPhone() { return receiverPhone; }
    public void setReceiverPhone(String receiverPhone) { this.receiverPhone = receiverPhone; }

    public String getReceiverAddress() { return receiverAddress; }
    public void setReceiverAddress(String receiverAddress) { this.receiverAddress = receiverAddress; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public String getCardName() { return cardName; }
    public void setCardName(String cardName) { this.cardName = cardName; }

    public String getCardLast4() { return cardLast4; }
    public void setCardLast4(String cardLast4) { this.cardLast4 = cardLast4; }

    public String getStripePaymentIntentId() { return stripePaymentIntentId; }
    public void setStripePaymentIntentId(String stripePaymentIntentId) { this.stripePaymentIntentId = stripePaymentIntentId; }
}