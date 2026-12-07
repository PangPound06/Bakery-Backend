package com.app.my_project.entity;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.app.my_project.common.Money;
import com.app.my_project.common.PoPayment;
import com.app.my_project.common.PoStatus;

/**
 * ใบสั่งซื้อ (PO) ถึง Supplier — หนึ่งใบมีได้หลายรายการ
 *
 * ช่วงชีวิต: pending → confirmed → delivered (รับของ: ตั้งวันที่รับ + วันครบกำหนดชำระ) / rejected
 * คอลัมน์ item_* เดิมในตารางเลิกใช้แล้ว (ดู db/2026-12-supplier-purchasing.sql)
 */
@Entity
@Table(name = "tb_purchase_orders")
public class PurchaseOrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "supplier_id", nullable = false)
    private Long supplierId;

    /** ชื่อ Supplier ณ วันที่สั่ง */
    @Column(name = "supplier_name")
    private String supplierName;

    @Column(name = "po_code", unique = true)
    private String poCode;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "po_id", nullable = false)
    @OrderBy("id")
    private List<PurchaseOrderLineEntity> lines = new ArrayList<>();

    /** ผลรวมของทุกบรรทัด */
    private Double total = 0.0;

    @Column(name = "po_status")
    private String status = PoStatus.PENDING.value;

    @Column(name = "payment_status")
    private String paymentStatus = PoPayment.UNPAID.value;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    /** วันที่รับของ + จำนวนวันเครดิตของ Supplier (Net 15/30/45) */
    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @PrePersist
    void prePersist() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    /** แทนรายการทั้งหมด และคิดยอดรวมใหม่ */
    public void replaceLines(List<PurchaseOrderLineEntity> newLines) {
        lines.clear();
        lines.addAll(newLines);
        total = Money.baht(newLines.stream().mapToDouble(PurchaseOrderLineEntity::getLineTotal).sum());
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getSupplierId() { return supplierId; }
    public void setSupplierId(Long supplierId) { this.supplierId = supplierId; }

    public String getSupplierName() { return supplierName; }
    public void setSupplierName(String supplierName) { this.supplierName = supplierName; }

    public String getPoCode() { return poCode; }
    public void setPoCode(String poCode) { this.poCode = poCode; }

    public List<PurchaseOrderLineEntity> getLines() { return lines; }

    public Double getTotal() { return total; }
    public void setTotal(Double total) { this.total = total; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }

    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }

    public LocalDateTime getPaidAt() { return paidAt; }
    public void setPaidAt(LocalDateTime paidAt) { this.paidAt = paidAt; }
}
