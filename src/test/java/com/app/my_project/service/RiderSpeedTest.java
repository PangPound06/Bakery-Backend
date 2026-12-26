package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.app.my_project.common.DeliveredTrip;
import com.app.my_project.repository.DeliveryTrackingRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** เวลาถึงคิดจากความเร็วเฉลี่ยของการส่งจริง ไม่เอาเที่ยวที่ผิดปกติ */
@ExtendWith(MockitoExtension.class)
class RiderSpeedTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 27, 12, 0);

    @Mock private DeliveryTrackingRepository tracking;
    @InjectMocks private RiderSpeed speed;

    private static DeliveredTrip trip(double km, double minutes) {
        return new DeliveredTrip(km * 1000, NOW, NOW.plusSeconds(Math.round(minutes * 60)));
    }

    @Test
    @DisplayName("ส่งจริงครบ 5 เที่ยว → ระยะรวม ÷ เวลารวม (เที่ยวไกลมีน้ำหนักมากกว่า)")
    void measured() {
        List<DeliveredTrip> trips = List.of(trip(10, 30), trip(10, 30), trip(10, 30), trip(10, 30), trip(2, 12));

        RiderSpeed.Average average = RiderSpeed.of(trips);

        assertThat(average.measured()).isTrue();
        assertThat(average.metersPerSecond()).isCloseTo(42_000.0 / (132 * 60), offset(0.0001));
    }

    @Test
    @DisplayName("ส่งจริงไม่ถึง 5 เที่ยว → ค่าประมาณ 25 กม./ชม.")
    void tooFew_default() {
        RiderSpeed.Average average = RiderSpeed.of(Collections.nCopies(4, trip(10, 30)));

        assertThat(average.measured()).isFalse();
        assertThat(average.metersPerSecond()).isEqualTo(RiderSpeed.DEFAULT_MPS);
    }

    @Test
    @DisplayName("กดเริ่มแล้วส่งสำเร็จทันที / ลืมกดส่งสำเร็จ → ไม่นับ")
    void abnormalTrips_ignored() {
        List<DeliveredTrip> trips = new ArrayList<>(Collections.nCopies(5, trip(10, 30)));
        trips.add(trip(10, 0));
        trips.add(trip(10, 0.5));
        trips.add(trip(10, 600));

        assertThat(RiderSpeed.of(trips)).isEqualTo(RiderSpeed.of(Collections.nCopies(5, trip(10, 30))));
        assertThat(RiderSpeed.of(trips.subList(1, 8)).measured()).isFalse();
    }

    @Test
    @DisplayName("จำค่าไว้ 10 นาที ไม่ถามฐานข้อมูลทุกครั้งที่หน้าติดตามดึงข้อมูล")
    void cached() {
        when(tracking.findTripsCompletedSince(any())).thenReturn(List.of());

        speed.average(NOW);
        speed.average(NOW.plusMinutes(9));
        verify(tracking, times(1)).findTripsCompletedSince(NOW.minusDays(7));

        speed.average(NOW.plusMinutes(11));
        verify(tracking, times(2)).findTripsCompletedSince(any());
    }
}
