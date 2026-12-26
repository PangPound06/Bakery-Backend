package com.app.my_project.common;

import java.time.Duration;
import java.time.LocalDateTime;

/** การส่งจริงหนึ่งเที่ยว: ระยะตามเส้นทาง + เวลาที่ไรเดอร์กดเริ่มจัดส่งและส่งสำเร็จ */
public record DeliveredTrip(Double meters, LocalDateTime startedAt, LocalDateTime completedAt) {

    public double seconds() {
        return Duration.between(startedAt, completedAt).toMillis() / 1000.0;
    }

    /** ความเร็วเฉลี่ยทั้งเที่ยว รวมเวลารถติด/ไฟแดงแล้ว */
    public double metersPerSecond() {
        double seconds = seconds();
        return seconds > 0 ? meters / seconds : Double.POSITIVE_INFINITY;
    }
}
