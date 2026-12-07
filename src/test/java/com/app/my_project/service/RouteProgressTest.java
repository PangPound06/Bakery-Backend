package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import com.app.my_project.common.GeoPoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

class RouteProgressTest {

    private final GeoPoint a = new GeoPoint(13.750, 100.500);
    private final GeoPoint b = new GeoPoint(13.760, 100.500);
    private final GeoPoint c = new GeoPoint(13.770, 100.500);
    private final List<GeoPoint> route = List.of(a, b, c);

    @Test
    @DisplayName("ไรเดอร์อยู่ที่จุดกลางเส้นทาง → เหลือครึ่งหลัง")
    void remaining_fromMiddle() {
        assertThat(RouteProgress.remainingMeters(route, b)).isCloseTo(b.distanceTo(c), offset(1.0));
    }

    @Test
    @DisplayName("ยังไม่ออกจากร้าน → เหลือทั้งเส้น")
    void remaining_fromStart() {
        assertThat(RouteProgress.remainingMeters(route, a)).isCloseTo(RouteProgress.length(route), offset(1.0));
    }

    @Test
    @DisplayName("ETA ใช้ความเร็วจาก ORS ถ้ามี ไม่งั้น 25 กม./ชม.")
    void eta() {
        assertThat(RouteProgress.etaSeconds(1000, 2000.0, 100.0)).isCloseTo(50, offset(0.01));
        assertThat(RouteProgress.etaSeconds(25_000, null, null)).isCloseTo(3600, offset(0.01));
    }
}
