package com.app.my_project.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import com.app.my_project.dto.request.SupplyItemRequest;
import com.app.my_project.entity.SupplyItemEntity;
import com.app.my_project.repository.SupplyItemRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupplyItemServiceTest {

    @Mock private SupplyItemRepository items;
    private SupplyItemService service;

    @BeforeEach
    void setUp() {
        service = new SupplyItemService(items);
    }

    @Test
    @DisplayName("ตัดช่องว่างเกินก่อนบันทึก")
    void create_normalizesName() {
        when(items.existsByNameIgnoreCaseAndUnit("แป้ง สาลี", "กก.")).thenReturn(false);
        when(items.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SupplyItemService.Result r = service.create(new SupplyItemRequest("  แป้ง   สาลี ", " กก. ", "วัตถุดิบ"));

        assertThat(r.outcome()).isEqualTo(SupplyItemService.Outcome.OK);
        assertThat(r.item().getName()).isEqualTo("แป้ง สาลี");
        assertThat(r.item().isActive()).isTrue();
    }

    @Test
    @DisplayName("ชื่อ + หน่วยซ้ำ (ไม่สนตัวพิมพ์) → DUPLICATE")
    void create_duplicate() {
        when(items.existsByNameIgnoreCaseAndUnit("Butter", "ก้อน")).thenReturn(true);

        assertThat(service.create(new SupplyItemRequest("Butter", "ก้อน", "วัตถุดิบ")).outcome())
                .isEqualTo(SupplyItemService.Outcome.DUPLICATE);
        verify(items, never()).save(any());
    }

    @Test
    @DisplayName("ไม่มีชื่อ / ประเภทที่ไม่รู้จัก → INVALID")
    void create_invalid() {
        assertThat(service.create(new SupplyItemRequest(" ", "กก.", "วัตถุดิบ")).outcome())
                .isEqualTo(SupplyItemService.Outcome.INVALID);
        assertThat(service.create(new SupplyItemRequest("แป้ง", "กก.", "ของกิน")).outcome())
                .isEqualTo(SupplyItemService.Outcome.INVALID);
        verifyNoInteractions(items);
    }

    @Test
    @DisplayName("ปิด/เปิดใช้สลับกัน")
    void toggleActive() {
        SupplyItemEntity item = new SupplyItemEntity();
        item.setActive(true);
        when(items.findById(3L)).thenReturn(Optional.of(item));
        when(items.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.toggleActive(3L).item().isActive()).isFalse();
    }
}
