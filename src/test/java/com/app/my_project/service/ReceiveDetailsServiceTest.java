package com.app.my_project.service;

import com.app.my_project.common.Fulfillment;
import com.app.my_project.entity.StoreBranchEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReceiveDetailsService — ตรวจข้อมูลการรับสินค้าจากหน้า checkout")
class ReceiveDetailsServiceTest {

    @Mock private StoreBranchService branchService;
    @Mock private ReceiveSlotService slotService;
    private ReceiveDetailsService service;

    @BeforeEach
    void setUp() {
        service = new ReceiveDetailsService(branchService, slotService);
    }

    private static ReceiveDetailsService.Request delivery(String phone, String address) {
        return new ReceiveDetailsService.Request("delivery", " สมชาย ", phone, address, "  ", null, null);
    }

    private static StoreBranchEntity branch(long id, boolean active) {
        StoreBranchEntity b = new StoreBranchEntity();
        b.setId(id);
        b.setName("สาขาสยาม");
        b.setActive(active);
        return b;
    }

    @Test
    @DisplayName("จัดส่ง: ตัดช่องว่าง เก็บเบอร์เป็นตัวเลขล้วน หมายเหตุว่าง = null")
    void delivery_cleansInput() {
        when(slotService.resolve(null)).thenReturn(Optional.empty());

        ReceiveDetailsService.Details d = service.resolve(delivery("081-234-5678", " 1 ถนนสุขุมวิท "));

        assertThat(d.fulfillment()).isEqualTo(Fulfillment.DELIVERY);
        assertThat(d.name()).isEqualTo("สมชาย");
        assertThat(d.phone()).isEqualTo("0812345678");
        assertThat(d.address()).isEqualTo("1 ถนนสุขุมวิท");
        assertThat(d.note()).isNull();
        assertThat(d.receiveAt()).isNull();
        assertThat(d.branchId()).isNull();
    }

    @Test
    @DisplayName("จัดส่งแต่ไม่มีที่อยู่ → ปฏิเสธ")
    void delivery_requiresAddress() {
        assertThatThrownBy(() -> service.resolve(delivery("0812345678", "  ")))
                .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class)
                .hasMessageContaining("ที่อยู่");
    }

    @Test
    @DisplayName("เบอร์โทรไม่ขึ้นต้น 0 / สั้นไป / ยาวไป → ปฏิเสธ")
    void invalidPhone() {
        for (String phone : new String[] { "1812345678", "08123", "081234567890", "", null }) {
            assertThatThrownBy(() -> service.resolve(delivery(phone, "บ้าน")))
                    .as(String.valueOf(phone))
                    .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class)
                    .hasMessageContaining("เบอร์โทร");
        }
    }

    @Test
    @DisplayName("รับที่ร้าน: ไม่ต้องมีที่อยู่ คัดลอกชื่อสาขาเป็นที่อยู่ และเก็บเวลาที่เลือก")
    void pickup_usesBranch() {
        LocalDateTime at = LocalDateTime.parse("2026-11-15T15:00");
        when(branchService.findById(3L)).thenReturn(Optional.of(branch(3L, true)));
        when(slotService.resolve("2026-11-15T15:00")).thenReturn(Optional.of(at));

        ReceiveDetailsService.Details d = service.resolve(new ReceiveDetailsService.Request(
                "pickup", "สมชาย", "021234567", null, null, "2026-11-15T15:00", 3L));

        assertThat(d.fulfillment()).isEqualTo(Fulfillment.PICKUP);
        assertThat(d.address()).isEqualTo("รับที่ร้าน: สาขาสยาม");
        assertThat(d.branchId()).isEqualTo(3L);
        assertThat(d.receiveAt()).isEqualTo(at);
    }

    @Test
    @DisplayName("รับที่ร้านแต่ไม่เลือกสาขา / สาขาปิดอยู่ → ปฏิเสธ")
    void pickup_requiresActiveBranch() {
        when(branchService.findById(4L)).thenReturn(Optional.of(branch(4L, false)));

        for (Long id : new Long[] { null, 4L }) {
            assertThatThrownBy(() -> service.resolve(new ReceiveDetailsService.Request(
                    "pickup", "สมชาย", "0812345678", null, null, null, id)))
                    .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class)
                    .hasMessageContaining("สาขา");
        }
        verifyNoInteractions(slotService);
    }

    @Test
    @DisplayName("วิธีรับที่ไม่รู้จัก → ปฏิเสธ")
    void unknownFulfillment() {
        assertThatThrownBy(() -> service.resolve(new ReceiveDetailsService.Request(
                "drone", "สมชาย", "0812345678", "บ้าน", null, null, null)))
                .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class);
    }

    @Test
    @DisplayName("เวลารับเลือกไม่ได้ → ส่งข้อความของ ReceiveSlotService ต่อ")
    void invalidTime_passesMessage() {
        when(slotService.resolve("2026-11-15T09:00"))
                .thenThrow(new ReceiveSlotService.InvalidReceiveTimeException("เวลานี้เลือกไม่ได้แล้ว"));

        assertThatThrownBy(() -> service.resolve(new ReceiveDetailsService.Request(
                "delivery", "สมชาย", "0812345678", "บ้าน", null, "2026-11-15T09:00", null)))
                .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class)
                .hasMessage("เวลานี้เลือกไม่ได้แล้ว");
    }

    @Test
    @DisplayName("หมุดปลายทาง (จัดส่ง): เก็บพิกัดไว้ใช้กับระบบติดตาม")
    void delivery_keepsPin() {
        when(slotService.resolve(null)).thenReturn(Optional.empty());

        ReceiveDetailsService.Details d = service.resolve(new ReceiveDetailsService.Request(
                "delivery", "สมชาย", "0812345678", "บ้าน", null, null, null, 13.7563, 100.5018));

        assertThat(d.destination()).isEqualTo(new com.app.my_project.delivery.GeoPoint(13.7563, 100.5018));
    }

    @Test
    @DisplayName("หมุดนอกประเทศไทย (เช่น 0,0 หรือสลับ lat/lng) → ปฏิเสธ")
    void delivery_pinOutsideThailand_rejected() {
        assertThatThrownBy(() -> service.resolve(new ReceiveDetailsService.Request(
                "delivery", "สมชาย", "0812345678", "บ้าน", null, null, null, 100.5, 13.7)))
                .isInstanceOf(ReceiveDetailsService.InvalidReceiveDetailsException.class);
    }

    @Test
    @DisplayName("ไม่ปักหมุด (หน้าเว็บรุ่นเก่า) ยังสั่งได้ ปลายทางเป็น null")
    void delivery_withoutPin_ok() {
        when(slotService.resolve(null)).thenReturn(Optional.empty());
        assertThat(service.resolve(delivery("0812345678", "บ้าน")).destination()).isNull();
    }
}
