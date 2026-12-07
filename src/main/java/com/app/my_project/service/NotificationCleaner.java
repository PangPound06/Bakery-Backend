package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import com.app.my_project.repository.NotificationRepository;

/**
 * ลบการแจ้งเตือนเก่าวันละครั้ง ไม่ให้ tb_notification สะสมไม่จบ (BUSINESS_RULES.md ข้อ 10)
 *
 * - อ่านแล้วเกิน 7 วัน → ลบ (ลูกค้าเห็นแล้ว ข้อมูลจริงยังอยู่ที่หน้าคำสั่งซื้อ/การจอง)
 * - ทุกรายการเกิน 30 วัน → ลบ แม้ยังไม่อ่าน (ขั้นตอนเก่าขนาดนั้นไม่มีประโยชน์แล้ว)
 */
@Component
public class NotificationCleaner {

    private static final Logger log = LoggerFactory.getLogger(NotificationCleaner.class);

    static final Duration KEEP_READ = Duration.ofDays(7);
    static final Duration KEEP_ANY = Duration.ofDays(30);

    private final NotificationRepository repository;

    public NotificationCleaner(NotificationRepository repository) {
        this.repository = repository;
    }

    /** ทุกวัน 03:17 น. (เวลาไทย) — ช่วงที่ร้านปิด คนใช้น้อย */
    @Scheduled(cron = "0 17 3 * * *", zone = "Asia/Bangkok")
    public void scheduledCleanup() {
        cleanup(LocalDateTime.now());
    }

    @Transactional
    public int cleanup(LocalDateTime now) {
        int read = repository.deleteReadBefore(now.minus(KEEP_READ));
        int expired = repository.deleteCreatedBefore(now.minus(KEEP_ANY));
        if (read + expired > 0)
            log.info("ลบการแจ้งเตือนเก่า: อ่านแล้วเกิน 7 วัน {} รายการ · เกิน 30 วัน {} รายการ", read, expired);
        return read + expired;
    }
}
