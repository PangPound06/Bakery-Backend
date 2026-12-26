package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.Shortage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** order หนึ่งใบออกจากสาขาเดียวที่มีของครบ — ใกล้หมุดที่สุดก่อน */
@ExtendWith(MockitoExtension.class)
class BranchPickerTest {

    private static final GeoPoint HOME = new GeoPoint(13.75, 100.50);
    private static final List<Need> CART = List.of(new Need(10L, "เค้ก", 4), new Need(11L, "คุกกี้", 2));

    @Mock private StoreBranchService branches;
    @Mock private StockService stock;
    @InjectMocks private BranchPicker picker;

    private static StoreBranchEntity branch(long id, String name) {
        StoreBranchEntity b = new StoreBranchEntity();
        b.setId(id);
        b.setName(name);
        return b;
    }

    private void nearThenFar() {
        when(branches.activeByDistance(HOME)).thenReturn(List.of(branch(1, "ใกล้"), branch(2, "ไกล")));
    }

    @Test
    @DisplayName("สาขาใกล้มีครบ → ใช้สาขาใกล้ · ใกล้ขาด → ใช้สาขาถัดไปที่มีครบ")
    void delivery_nearestWithEverything() {
        nearThenFar();
        when(stock.shortages(1L, CART)).thenReturn(List.of());
        assertThat(picker.pick(null, HOME, CART)).isEqualTo(1L);

        when(stock.shortages(1L, CART)).thenReturn(List.of(new Shortage("เค้ก", 4, 0)));
        when(stock.shortages(2L, CART)).thenReturn(List.of());
        assertThat(picker.pick(null, HOME, CART)).isEqualTo(2L);
    }

    @Test
    @DisplayName("ไม่มีสาขาไหนครบ → ปฏิเสธ และบอกของที่ขาดจากสาขาที่ขาดน้อยที่สุด")
    void delivery_noneComplete() {
        nearThenFar();
        when(stock.shortages(1L, CART)).thenReturn(List.of(new Shortage("เค้ก", 4, 0), new Shortage("คุกกี้", 2, 1)));
        when(stock.shortages(2L, CART)).thenReturn(List.of(new Shortage("เค้ก", 4, 3)));

        assertThatThrownBy(() -> picker.pick(null, HOME, CART))
                .isInstanceOf(PricingService.CartValidationException.class)
                .hasMessageContaining("ไกล").hasMessageContaining("มี 3 ต้องการ 4").hasMessageNotContaining("คุกกี้");
    }

    @Test
    @DisplayName("มารับที่ร้าน: ใช้สาขาที่เลือกเท่านั้น ของไม่ครบไม่สลับสาขาให้เอง")
    void pickup_onlyChosenBranch() {
        when(stock.shortages(2L, CART)).thenReturn(List.of());
        assertThat(picker.pick(2L, null, CART)).isEqualTo(2L);

        when(stock.shortages(2L, CART)).thenReturn(List.of(new Shortage("เค้ก", 4, 1)));
        assertThatThrownBy(() -> picker.pick(2L, null, CART))
                .isInstanceOf(PricingService.CartValidationException.class).hasMessageContaining("เค้ก");
        verifyNoInteractions(branches);
    }
}
