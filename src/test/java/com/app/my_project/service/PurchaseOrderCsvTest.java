package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import com.app.my_project.common.PoPayment;
import com.app.my_project.common.PoStatus;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;
import com.app.my_project.entity.SupplyItemEntity;

import static org.assertj.core.api.Assertions.assertThat;

class PurchaseOrderCsvTest {

    private static SupplyItemEntity item(long id, String name, String unit) {
        SupplyItemEntity i = new SupplyItemEntity();
        i.setId(id);
        i.setName(name);
        i.setUnit(unit);
        return i;
    }

    @Test
    @DisplayName("ขึ้นต้นด้วย BOM + หัวตาราง แล้วหนึ่งแถวต่อหนึ่งรายการ")
    void oneRowPerLine() {
        PurchaseOrderEntity po = new PurchaseOrderEntity();
        po.setPoCode("PO-2026-001");
        po.setSupplierName("ร้านแป้งดี");
        po.setStatus(PoStatus.DELIVERED.value);
        po.setPaymentStatus(PoPayment.PAID.value);
        po.setCreatedAt(LocalDateTime.parse("2026-12-01T09:00"));
        po.setReceivedAt(LocalDateTime.parse("2026-12-02T10:00"));
        po.setDueDate(LocalDate.parse("2027-01-01"));
        po.replaceLines(List.of(
                PurchaseOrderLineEntity.of(item(1, "แป้งสาลี", "กก."), 2.5, 40),
                PurchaseOrderLineEntity.of(item(2, "กล่อง, เค้ก", "ใบ"), 100, 5)));

        String[] rows = PurchaseOrderCsv.of(List.of(po), Map.of(1L, "วัตถุดิบ")).split("\r\n");

        assertThat(rows[0]).startsWith(PurchaseOrderCsv.BOM + "วันที่สั่ง,รหัส PO,Supplier,รายการ");
        assertThat(rows).hasSize(3);
        assertThat(rows[1]).isEqualTo(
                "2026-12-01,PO-2026-001,ร้านแป้งดี,แป้งสาลี,วัตถุดิบ,2.5,กก.,40.00,100.00,600.00,ได้รับแล้ว,2026-12-02,2027-01-01,ชำระแล้ว,,");
        assertThat(rows[2]).contains(",\"กล่อง, เค้ก\",,100,ใบ,5.00,500.00,");
    }

    @Test
    @DisplayName("กัน Excel ตีความข้อความเป็นสูตร และ escape เครื่องหมายคำพูด")
    void escapesCells() {
        assertThat(PurchaseOrderCsv.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(PurchaseOrderCsv.cell("+66")).isEqualTo("'+66");
        assertThat(PurchaseOrderCsv.cell(null)).isEmpty();
    }
}
