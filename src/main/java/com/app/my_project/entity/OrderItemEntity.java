package com.app.my_project.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "tb_order_items", indexes = {
        @Index(name = "idx_order_items_order_id", columnList = "order_id"),
        @Index(name = "idx_order_items_product_id", columnList = "product_id")
})
public class OrderItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "product_name")
    private String productName;

    private Double price;
    private Integer quantity;

    @Column(name = "selected_option")
    private String selectedOption;

    /** หมายเหตุของลูกค้าต่อรายการนี้ (เช่น "ไม่หวาน") — ไม่มีผลกับราคา */
    @Column(name = "note", length = 200)
    private String note;

    @Column(name = "image") // ✅ เพิ่ม field นี้
    private String image;

    /**
     * จำนวนชิ้นที่ถูกยกเลิกไปแล้วจากรายการนี้
     *
     * ตั้งค่าเริ่มต้นเป็น 0 เพราะคอลัมน์ฝั่ง DB เป็น NOT NULL DEFAULT 0
     * ถ้าปล่อยเป็น null Hibernate จะ insert null ลงไปแล้ว order ใหม่สร้างไม่ผ่าน
     */
    @Column(name = "cancelled_qty")
    private Integer cancelledQty = 0;

    // ===== Getters and Setters =====
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public Double getPrice() {
        return price;
    }

    public void setPrice(Double price) {
        this.price = price;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public String getSelectedOption() {
        return selectedOption;
    }

    public void setSelectedOption(String selectedOption) {
        this.selectedOption = selectedOption;
    }

    public String getImage() {
        return image;
    }

    public void setImage(String image) {
        this.image = image;
    }

    public Integer getCancelledQty() {
        return cancelledQty == null ? 0 : cancelledQty;
    }

    public void setCancelledQty(Integer cancelledQty) {
        this.cancelledQty = cancelledQty;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
