package com.app.my_project.entity;

import jakarta.persistence.*;
import com.app.my_project.common.Money;

/** หนึ่งบรรทัดใน PO — ชื่อ/หน่วยเก็บ ณ วันที่สั่ง (แก้รายการทีหลัง PO เก่าไม่เปลี่ยน) */
@Entity
@Table(name = "tb_purchase_order_items")
public class PurchaseOrderLineEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "supply_item_id", nullable = false)
    private Long supplyItemId;

    @Column(name = "item_name", nullable = false, length = 120)
    private String itemName;

    @Column(nullable = false, length = 20)
    private String unit;

    @Column(nullable = false)
    private double qty;

    @Column(name = "unit_price", nullable = false)
    private double unitPrice;

    @Column(name = "line_total", nullable = false)
    private double lineTotal;

    public static PurchaseOrderLineEntity of(SupplyItemEntity item, double qty, double unitPrice) {
        PurchaseOrderLineEntity line = new PurchaseOrderLineEntity();
        line.supplyItemId = item.getId();
        line.itemName = item.getName();
        line.unit = item.getUnit();
        line.qty = Money.qty(qty);
        line.unitPrice = Money.baht(unitPrice);
        line.lineTotal = Money.baht(line.qty * line.unitPrice);
        return line;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getSupplyItemId() { return supplyItemId; }
    public void setSupplyItemId(Long supplyItemId) { this.supplyItemId = supplyItemId; }

    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }

    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }

    public double getQty() { return qty; }
    public void setQty(double qty) { this.qty = qty; }

    public double getUnitPrice() { return unitPrice; }
    public void setUnitPrice(double unitPrice) { this.unitPrice = unitPrice; }

    public double getLineTotal() { return lineTotal; }
    public void setLineTotal(double lineTotal) { this.lineTotal = lineTotal; }
}
