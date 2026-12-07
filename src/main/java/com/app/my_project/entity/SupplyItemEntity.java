package com.app.my_project.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** ของที่ร้านซื้อจาก Supplier (วัตถุดิบ / บรรจุภัณฑ์ / อุปกรณ์) — PO เลือกจากรายการนี้ ไม่พิมพ์ชื่อเอง */
@Entity
@Table(name = "tb_supply_items")
public class SupplyItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 20)
    private String unit;

    @Column(nullable = false, length = 30)
    private String category;

    /** ปิดใช้ = เลือกใน PO ใหม่ไม่ได้ แต่ประวัติการซื้อยังอยู่ */
    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
