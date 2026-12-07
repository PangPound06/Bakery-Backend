package com.app.my_project.service;

import com.app.my_project.common.PoPayment;
import com.app.my_project.common.PoStatus;
import com.app.my_project.dto.request.PurchaseOrderRequest;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;
import com.app.my_project.entity.SupplierEntity;
import com.app.my_project.entity.SupplyItemEntity;
import com.app.my_project.repository.PurchaseOrderRepository;
import com.app.my_project.repository.SupplierRepository;
import com.app.my_project.repository.SupplyItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** กติกา PO — BUSINESS_RULES.md ข้อ 12 */
@ExtendWith(MockitoExtension.class)
class PurchaseOrderServiceTest {

    /** 7 ธ.ค. 2026 10:00 เวลาไทย */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T03:00:00Z"), ZoneId.of("Asia/Bangkok"));
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock private PurchaseOrderRepository orders;
    @Mock private SupplierRepository suppliers;
    @Mock private SupplyItemRepository items;

    private PurchaseOrderService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseOrderService(orders, suppliers, items, CLOCK);
    }

    private static SupplierEntity supplier(String status, String terms) {
        SupplierEntity s = new SupplierEntity();
        s.setId(1L);
        s.setName("ร้านแป้งดี");
        s.setStatus(status);
        s.setPaymentTerms(terms);
        return s;
    }

    private static SupplyItemEntity item(long id, String name, String unit, boolean active) {
        SupplyItemEntity i = new SupplyItemEntity();
        i.setId(id);
        i.setName(name);
        i.setUnit(unit);
        i.setCategory("วัตถุดิบ");
        i.setActive(active);
        return i;
    }

    private static PurchaseOrderRequest request(PurchaseOrderRequest.Line... lines) {
        return new PurchaseOrderRequest(1L, "  ส่งก่อน 9 โมง  ", List.of(lines));
    }

    private static PurchaseOrderRequest.Line line(long itemId, double qty, double price) {
        return new PurchaseOrderRequest.Line(itemId, qty, price);
    }

    private static PurchaseOrderEntity po(PoStatus status, PoPayment payment) {
        PurchaseOrderEntity po = new PurchaseOrderEntity();
        po.setId(9L);
        po.setSupplierId(1L);
        po.setStatus(status.value);
        po.setPaymentStatus(payment.value);
        po.replaceLines(List.of(PurchaseOrderLineEntity.of(item(5, "แป้งสาลี", "กก.", true), 2, 40)));
        return po;
    }

    private void saveReturnsArgument() {
        when(orders.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @Nested
    @DisplayName("create()")
    class Create {

        @Test
        @DisplayName("หลายรายการ: ชื่อ/หน่วยจากรายการวัตถุดิบ ยอดรวมคิดที่ server ชื่อ Supplier จาก DB")
        void multipleLines_totalComputedOnServer() {
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", "Net 30 วัน")));
            when(items.findAllById(List.of(5L, 6L))).thenReturn(List.of(
                    item(5, "แป้งสาลี", "กก.", true), item(6, "เนยจืด", "ก้อน", true)));
            when(orders.countByPoCodeStartingWith("PO-2026-")).thenReturn(2L);
            when(orders.existsByPoCode(anyString())).thenReturn(false);
            saveReturnsArgument();

            PurchaseOrderService.Result r = service.create(request(line(5, 2.5, 38.4), line(6, 10, 95)));

            assertThat(r.outcome()).isEqualTo(PurchaseOrderService.Outcome.OK);
            PurchaseOrderEntity po = r.po();
            assertThat(po.getSupplierName()).isEqualTo("ร้านแป้งดี");
            assertThat(po.getPoCode()).isEqualTo("PO-2026-003");
            assertThat(po.getNote()).isEqualTo("ส่งก่อน 9 โมง");
            assertThat(po.getLines()).extracting(PurchaseOrderLineEntity::getItemName).containsExactly("แป้งสาลี", "เนยจืด");
            assertThat(po.getLines().get(0).getLineTotal()).isEqualTo(96.0);   // 2.5 × 38.40
            assertThat(po.getTotal()).isEqualTo(1046.0);                       // 96 + 950
            assertThat(po.getStatus()).isEqualTo("pending");
            assertThat(po.getPaymentStatus()).isEqualTo("unpaid");
        }

        @Test
        @DisplayName("เลข PO ข้ามเลขที่มีอยู่แล้ว")
        void poCode_skipsTaken() {
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", null)));
            when(items.findAllById(List.of(5L))).thenReturn(List.of(item(5, "แป้งสาลี", "กก.", true)));
            when(orders.countByPoCodeStartingWith("PO-2026-")).thenReturn(0L);
            when(orders.existsByPoCode("PO-2026-001")).thenReturn(true);
            when(orders.existsByPoCode("PO-2026-002")).thenReturn(false);
            saveReturnsArgument();

            assertThat(service.create(request(line(5, 1, 10))).po().getPoCode()).isEqualTo("PO-2026-002");
        }

        @Test
        @DisplayName("Supplier ถูกระงับ → สร้างไม่ได้")
        void suspendedSupplier() {
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("suspended", null)));

            assertThat(service.create(request(line(5, 1, 10))).outcome())
                    .isEqualTo(PurchaseOrderService.Outcome.SUPPLIER_UNAVAILABLE);
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("ไม่มีรายการ / จำนวน 0 / ราคาติดลบ / เลือกรายการซ้ำ → INVALID")
        void invalidLines() {
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", null)));

            for (PurchaseOrderRequest req : List.of(
                    request(),
                    request(line(5, 0, 10)),
                    request(line(5, 1, -1)),
                    request(line(5, 1, 10), line(5, 2, 10)))) {
                assertThat(service.create(req).outcome()).isEqualTo(PurchaseOrderService.Outcome.INVALID);
            }
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("รายการที่ปิดใช้ → เลือกใน PO ใหม่ไม่ได้")
        void inactiveItem() {
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", null)));
            when(items.findAllById(List.of(5L))).thenReturn(List.of(item(5, "แป้งสาลี", "กก.", false)));

            assertThat(service.create(request(line(5, 1, 10))).outcome())
                    .isEqualTo(PurchaseOrderService.Outcome.ITEM_UNAVAILABLE);
        }
    }

    @Nested
    @DisplayName("replaceLines()")
    class ReplaceLines {

        @Test
        @DisplayName("รับของแล้วแก้รายการไม่ได้")
        void deliveredIsLocked() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.DELIVERED, PoPayment.UNPAID)));

            assertThat(service.replaceLines(9L, request(line(5, 3, 40))).outcome())
                    .isEqualTo(PurchaseOrderService.Outcome.LOCKED);
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("รายการที่อยู่ในใบอยู่แล้วถูกปิดใช้ทีหลัง ยังแก้จำนวนได้")
        void keepsInactiveItemAlreadyOnPo() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.CONFIRMED, PoPayment.UNPAID)));
            when(items.findAllById(List.of(5L))).thenReturn(List.of(item(5, "แป้งสาลี", "กก.", false)));
            saveReturnsArgument();

            PurchaseOrderService.Result r = service.replaceLines(9L, request(line(5, 3, 40)));

            assertThat(r.outcome()).isEqualTo(PurchaseOrderService.Outcome.OK);
            assertThat(r.po().getTotal()).isEqualTo(120.0);
        }
    }

    @Nested
    @DisplayName("changeStatus()")
    class ChangeStatus {

        @Test
        @DisplayName("ได้รับแล้ว → บันทึกวันที่รับ + ครบกำหนด = วันที่รับ + เครดิต (Net 30)")
        void delivered_setsReceivedAndDueDate() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.CONFIRMED, PoPayment.UNPAID)));
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", "Net 30 วัน")));
            saveReturnsArgument();

            PurchaseOrderEntity po = service.changeStatus(9L, "delivered").po();

            assertThat(po.getStatus()).isEqualTo("delivered");
            assertThat(po.getReceivedAt()).isEqualTo(NOW);
            assertThat(po.getDueDate()).isEqualTo(LocalDate.of(2027, 1, 6));
        }

        @Test
        @DisplayName("ชำระทันที → ครบกำหนดวันที่รับของ")
        void delivered_payImmediately() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.PENDING, PoPayment.UNPAID)));
            when(suppliers.findById(1L)).thenReturn(Optional.of(supplier("active", "ชำระทันที")));
            saveReturnsArgument();

            assertThat(service.changeStatus(9L, "delivered").po().getDueDate()).isEqualTo(LocalDate.of(2026, 12, 7));
        }

        @Test
        @DisplayName("ปฏิเสธ → การจ่ายเป็นยกเลิก (ไม่ต้องจ่าย)")
        void rejected_cancelsPayment() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.PENDING, PoPayment.UNPAID)));
            saveReturnsArgument();

            PurchaseOrderEntity po = service.changeStatus(9L, "rejected").po();

            assertThat(po.getStatus()).isEqualTo("rejected");
            assertThat(po.getPaymentStatus()).isEqualTo("cancelled");
        }

        @Test
        @DisplayName("จ่ายแล้วปฏิเสธไม่ได้")
        void rejected_whenPaid() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.CONFIRMED, PoPayment.PAID)));

            assertThat(service.changeStatus(9L, "rejected").outcome())
                    .isEqualTo(PurchaseOrderService.Outcome.ALREADY_PAID);
            verify(orders, never()).save(any());
        }

        @Test
        @DisplayName("รับของแล้วย้อนสถานะไม่ได้")
        void finalIsLocked() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.DELIVERED, PoPayment.UNPAID)));

            assertThat(service.changeStatus(9L, "pending").outcome()).isEqualTo(PurchaseOrderService.Outcome.LOCKED);
        }

        @Test
        @DisplayName("สถานะที่ไม่รู้จัก → INVALID")
        void unknownStatus() {
            assertThat(service.changeStatus(9L, "shipped").outcome()).isEqualTo(PurchaseOrderService.Outcome.INVALID);
            verifyNoInteractions(orders);
        }
    }

    @Nested
    @DisplayName("changePayment()")
    class ChangePayment {

        @Test
        @DisplayName("ชำระแล้ว → บันทึกวันที่จ่าย · กลับเป็นยังไม่ชำระ → ล้างวันที่จ่าย")
        void paid_setsPaidAt() {
            PurchaseOrderEntity po = po(PoStatus.DELIVERED, PoPayment.UNPAID);
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po));
            saveReturnsArgument();

            service.changePayment(9L, "paid");
            assertThat(po.getPaymentStatus()).isEqualTo("paid");
            assertThat(po.getPaidAt()).isEqualTo(NOW);

            service.changePayment(9L, "unpaid");
            assertThat(po.getPaidAt()).isNull();
        }

        @Test
        @DisplayName("ตั้ง 'ยกเลิก' เองไม่ได้ (ระบบตั้งตอนปฏิเสธ PO)")
        void cancelledNotAllowed() {
            assertThat(service.changePayment(9L, "cancelled").outcome()).isEqualTo(PurchaseOrderService.Outcome.INVALID);
        }

        @Test
        @DisplayName("PO ที่ปฏิเสธแล้วเปลี่ยนการจ่ายไม่ได้")
        void rejectedIsLocked() {
            when(orders.findWithLinesById(9L)).thenReturn(Optional.of(po(PoStatus.REJECTED, PoPayment.CANCELLED)));

            assertThat(service.changePayment(9L, "paid").outcome()).isEqualTo(PurchaseOrderService.Outcome.LOCKED);
        }
    }
}
