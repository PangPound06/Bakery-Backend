package com.app.my_project.service;

import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.common.DeliveredTrip;
import com.app.my_project.repository.DeliveryTrackingRepository;

/**
 * ความเร็วที่ใช้คิดเวลาถึง — เฉลี่ยจากการส่งจริงของร้าน (BUSINESS_RULES.md ข้อ 11)
 *
 * ความเร็ว = ระยะทางรวม ÷ เวลารวม ของเที่ยวที่ส่งสำเร็จในช่วงที่ยังเก็บข้อมูลติดตามไว้
 * เที่ยวที่ใช้ได้ยังไม่ถึง {@link #MIN_TRIPS} → ใช้ค่าประมาณ {@link #DEFAULT_MPS}
 */
@Service
public class RiderSpeed {

    /** ค่าประมาณมอเตอร์ไซค์ในเมือง (25 กม./ชม.) */
    static final double DEFAULT_MPS = kmh(25);
    static final int MIN_TRIPS = 5;
    /** นอกช่วงนี้ไม่ใช่การส่งจริง — ช้าไป: ลืมกดส่งสำเร็จ · เร็วไป: กดเริ่มแล้วกดส่งสำเร็จทันที (ทดสอบ) */
    static final double MIN_MPS = kmh(5);
    static final double MAX_MPS = kmh(60);
    /** หน้าติดตามถามทุก 5 วินาที — ไม่ต้องคิดค่าเฉลี่ยใหม่ทุกครั้ง */
    private static final Duration REFRESH = Duration.ofMinutes(10);

    /** @param measured true = จากการส่งจริง, false = ค่าประมาณ */
    public record Average(double metersPerSecond, boolean measured) {}

    private final DeliveryTrackingRepository tracking;
    private Average average;
    private LocalDateTime computedAt;

    public RiderSpeed(DeliveryTrackingRepository tracking) {
        this.tracking = tracking;
    }

    public Average average() {
        return average(LocalDateTime.now());
    }

    synchronized Average average(LocalDateTime now) {
        if (average == null || computedAt.plus(REFRESH).isBefore(now)) {
            average = of(tracking.findTripsCompletedSince(now.minus(DeliveryTrackingCleaner.KEEP_COMPLETED)));
            computedAt = now;
        }
        return average;
    }

    static Average of(List<DeliveredTrip> trips) {
        List<DeliveredTrip> real = trips.stream()
                .filter(t -> t.metersPerSecond() >= MIN_MPS && t.metersPerSecond() <= MAX_MPS)
                .toList();
        if (real.size() < MIN_TRIPS)
            return new Average(DEFAULT_MPS, false);
        double meters = real.stream().mapToDouble(DeliveredTrip::meters).sum();
        double seconds = real.stream().mapToDouble(DeliveredTrip::seconds).sum();
        return new Average(meters / seconds, true);
    }

    static double kmh(double value) {
        return value * 1000 / 3600;
    }
}
