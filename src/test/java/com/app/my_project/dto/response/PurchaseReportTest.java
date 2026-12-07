package com.app.my_project.dto.response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import com.app.my_project.common.PoStatus;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;
import com.app.my_project.entity.SupplyItemEntity;

import static org.assertj.core.api.Assertions.assertThat;

class PurchaseReportTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 31);

    private static SupplyItemEntity item(long id, String name, String unit) {
        SupplyItemEntity i = new SupplyItemEntity();
        i.setId(id);
        i.setName(name);
        i.setUnit(unit);
        return i;
    }

    private static PurchaseOrderEntity po(long supplierId, String supplier, PoStatus status, String date,
                                          PurchaseOrderLineEntity... lines) {
        PurchaseOrderEntity po = new PurchaseOrderEntity();
        po.setSupplierId(supplierId);
        po.setSupplierName(supplier);
        po.setStatus(status.value);
        po.setCreatedAt(LocalDateTime.parse(date + "T09:00"));
        po.replaceLines(List.of(lines));
        return po;
    }

    private static final SupplyItemEntity FLOUR = item(1, "แป้งสาลี", "กก.");
    private static final SupplyItemEntity BOX = item(2, "กล่องเค้ก", "ใบ");

    private final List<PurchaseOrderEntity> pos = List.of(
            po(10, "ร้าน A", PoStatus.DELIVERED, "2026-10-05", PurchaseOrderLineEntity.of(FLOUR, 10, 40)),
            po(20, "ร้าน B", PoStatus.DELIVERED, "2026-12-01",
                    PurchaseOrderLineEntity.of(FLOUR, 20, 46), PurchaseOrderLineEntity.of(BOX, 100, 5)),
            po(10, "ร้าน A", PoStatus.CONFIRMED, "2026-12-03", PurchaseOrderLineEntity.of(FLOUR, 5, 40)),
            po(10, "ร้าน A", PoStatus.REJECTED, "2026-12-04", PurchaseOrderLineEntity.of(BOX, 50, 5)));

    private final PurchaseReport report = PurchaseReport.of(pos, Map.of(1L, "วัตถุดิบ", 2L, "บรรจุภัณฑ์"), FROM, TO);

    @Test
    @DisplayName("นับเฉพาะ PO ที่รับของแล้ว · ที่สั่งแต่ยังไม่รับแยกเป็นยอดรอรับ · ที่ปฏิเสธไม่นับ")
    void countsReceivedOnly() {
        assertThat(report.receivedTotal()).isEqualTo(1820.0);  // 400 + 920 + 500
        assertThat(report.receivedPoCount()).isEqualTo(2);
        assertThat(report.onOrderTotal()).isEqualTo(200.0);
    }

    @Test
    @DisplayName("ต่อรายการ: จำนวนรวม ราคาเฉลี่ย ราคาล่าสุด และ Supplier ล่าสุด")
    void byItem() {
        PurchaseReport.ItemSpend flour = report.byItem().get(0);
        assertThat(flour.name()).isEqualTo("แป้งสาลี");
        assertThat(flour.category()).isEqualTo("วัตถุดิบ");
        assertThat(flour.qty()).isEqualTo(30.0);
        assertThat(flour.total()).isEqualTo(1320.0);
        assertThat(flour.avgPrice()).isEqualTo(44.0);
        assertThat(flour.lastPrice()).isEqualTo(46.0);
        assertThat(flour.lastSupplier()).isEqualTo("ร้าน B");
        assertThat(flour.lastOrderedOn()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(report.byItem()).extracting(PurchaseReport.ItemSpend::name).containsExactly("แป้งสาลี", "กล่องเค้ก");
    }

    @Test
    @DisplayName("ต่อ Supplier เรียงจากยอดมากไปน้อย")
    void bySupplier() {
        assertThat(report.bySupplier()).extracting(PurchaseReport.SupplierSpend::supplierName).containsExactly("ร้าน B", "ร้าน A");
        assertThat(report.bySupplier().get(1).total()).isEqualTo(400.0);
    }

    @Test
    @DisplayName("รายเดือนครบทุกเดือนในช่วง เดือนที่ไม่ได้ซื้อเป็น 0")
    void byMonthFillsGaps() {
        assertThat(report.byMonth()).extracting(PurchaseReport.MonthSpend::month)
                .containsExactly("2026-10", "2026-11", "2026-12");
        assertThat(report.byMonth()).extracting(PurchaseReport.MonthSpend::total).containsExactly(400.0, 0.0, 1420.0);
    }
}
