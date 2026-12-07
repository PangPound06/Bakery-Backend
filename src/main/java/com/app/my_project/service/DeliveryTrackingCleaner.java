package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import com.app.my_project.repository.DeliveryTrackingRepository;

/**
 * ลบข้อมูลติดตามการจัดส่ง (เส้นทาง + ตำแหน่งไรเดอร์) ที่หมดประโยชน์แล้ว วันละครั้ง — BUSINESS_RULES.md ข้อ 11
 *
 * - ส่งสำเร็จแล้วเกิน 7 วัน → ลบ (ช่วงที่ลูกค้ายังอาจแจ้งปัญหา "ไม่ได้รับของ" ผ่านไปแล้ว)
 * - เริ่มส่งแต่ไม่เคยปิดงานเกิน 30 วัน → ลบ (ค้าง/ยกเลิกกลางทาง)
 *
 * ลบแค่ tb_delivery_tracking — ตัวคำสั่งซื้อ (tb_orders) เก็บไว้ตามเดิมเพื่อบัญชี/ประวัติการสั่งซื้อ
 */
@Component
public class DeliveryTrackingCleaner {

    private static final Logger log = LoggerFactory.getLogger(DeliveryTrackingCleaner.class);

    static final Duration KEEP_COMPLETED = Duration.ofDays(7);
    static final Duration KEEP_STALE = Duration.ofDays(30);

    private final DeliveryTrackingRepository repository;

    public DeliveryTrackingCleaner(DeliveryTrackingRepository repository) {
        this.repository = repository;
    }

    /** ทุกวัน 03:27 น. (เวลาไทย) — ช่วงร้านปิด */
    @Scheduled(cron = "0 27 3 * * *", zone = "Asia/Bangkok")
    public void scheduledCleanup() {
        cleanup(LocalDateTime.now());
    }

    @Transactional
    public int cleanup(LocalDateTime now) {
        int completed = repository.deleteCompletedBefore(now.minus(KEEP_COMPLETED));
        int stale = repository.deleteStaleBefore(now.minus(KEEP_STALE));
        if (completed + stale > 0)
            log.info("ลบข้อมูลติดตามการจัดส่ง: ส่งสำเร็จเกิน 7 วัน {} · ค้างเกิน 30 วัน {}", completed, stale);
        return completed + stale;
    }
}
