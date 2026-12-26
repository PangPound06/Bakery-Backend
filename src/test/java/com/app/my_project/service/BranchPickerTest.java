package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.Shortage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
    private BranchPicker picker;

    @BeforeEach
    void setUp() {
        picker = new BranchPicker(branches, stock, 35);
    }

    private static StoreBranchEntity branch(long id, String name, double lat, double lng) {
        StoreBranchEntity b = new StoreBranchEntity();
        b.setId(id);
        b.setName(name);
        b.setLatitude(lat);
        b.setLongitude(lng);
        return b;
    }

    private void nearThenFar() {
        when(branches.activeByDistance(HOME)).thenReturn(List.of(
                branch(1, "ใกล้", 13.76, 100.50), branch(2, "ไกล", 13.80, 100.60)));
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
    @DisplayName("สาขาใกล้ของขาด สาขาที่มีครบอยู่นอกระยะ → ไม่ส่งข้ามจังหวัด บอกว่าของขาด")
    void delivery_neverFromOutOfRangeBranch() {
        when(branches.activeByDistance(HOME)).thenReturn(List.of(
                branch(1, "กรุงเทพ", 13.7563, 100.5018), branch(2, "พัทยา", 12.9086, 100.8615)));
        when(stock.shortages(1L, CART)).thenReturn(List.of(new Shortage("เค้ก", 4, 0)));

        BranchPicker.DeliveryQuote quote = picker.quote(HOME, CART);

        assertThat(quote.status()).isEqualTo(BranchPicker.QuoteStatus.OUT_OF_STOCK);
        assertThat(quote.branch().getId()).isEqualTo(1L);
        verify(stock, never()).shortages(2L, CART);
    }

    @Test
    @DisplayName("ทุกสาขาอยู่นอกระยะ → สั่งไม่ได้ และบอกสาขาใกล้สุดกับระยะ")
    void delivery_outOfRange() {
        GeoPoint chiangMai = new GeoPoint(18.79, 98.98);
        when(branches.activeByDistance(chiangMai)).thenReturn(List.of(branch(1, "กรุงเทพ", 13.7563, 100.5018)));

        assertThat(picker.quote(chiangMai, CART).status()).isEqualTo(BranchPicker.QuoteStatus.OUT_OF_RANGE);
        assertThatThrownBy(() -> picker.pick(null, chiangMai, CART))
                .isInstanceOf(PricingService.CartValidationException.class)
                .hasMessageContaining("35 กม.").hasMessageContaining("กรุงเทพ");
        verifyNoInteractions(stock);
    }

    @Test
    @DisplayName("ในระยะ → บอกสาขาและระยะทาง · ไม่มีสาขาที่ตั้งพิกัด → ไม่กั้นการสั่ง")
    void delivery_quote() {
        GeoPoint kmitl = new GeoPoint(13.7299, 100.7782);
        when(branches.activeByDistance(kmitl)).thenReturn(List.of(branch(1, "กรุงเทพ", 13.7563, 100.5018)));
        when(stock.shortages(1L, CART)).thenReturn(List.of());

        BranchPicker.DeliveryQuote quote = picker.quote(kmitl, CART);
        assertThat(quote.status()).isEqualTo(BranchPicker.QuoteStatus.OK);
        assertThat(quote.km()).isBetween(29.0, 31.0);

        when(branches.activeByDistance(kmitl)).thenReturn(List.of());
        assertThat(picker.pick(null, kmitl, CART)).isNull();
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
