package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.repository.DineInOrderItemRepository;
import com.app.my_project.repository.DineInOrderRepository;
import com.app.my_project.repository.TableReservationRepository;

/**
 * ลบการจองโต๊ะและรอบอาหารทานที่ร้านที่จบแล้วเกิน 24 ชั่วโมง — BUSINESS_RULES.md ข้อ 6 และ 11
 *
 * - การจอง: เสร็จสิ้น / ยกเลิก นับจากเวลาที่เปลี่ยนสถานะ · รอยืนยัน / ยืนยันแล้ว ไม่แตะ
 * - รอบอาหาร: ยกเลิก หรือบิลของโต๊ะจ่ายแล้ว · รอบที่ยังไม่จ่าย (ลูกค้ายังนั่งอยู่) ไม่แตะ
 *
 * บิลที่จ่ายแล้วและรายการในบิลอยู่ใน tb_orders / tb_order_items (คัดลอกไว้ตอนเช็กบิล) จึงไม่หาย
 * ยอดขายในหน้า Manage Orders / Top Products ไม่กระทบ · ลบแบบ bulk ไม่ผ่าน entity listener จึงไม่สร้างการแจ้งเตือน
 */
@Component
public class FinishedRecordsCleaner {

    private static final Logger log = LoggerFactory.getLogger(FinishedRecordsCleaner.class);

    static final Duration KEEP = Duration.ofHours(24);
    /** สถานะการจองที่จบแล้ว (เสร็จสิ้น / ยกเลิก) — ใช้ร่วมกับปุ่มลบที่จบแล้วของแอดมิน */
    public static final List<String> FINISHED_RESERVATION_STATUSES = List.of("completed", "cancelled");

    private final TableReservationRepository reservationRepository;
    private final DineInOrderRepository dineInOrderRepository;
    private final DineInOrderItemRepository dineInOrderItemRepository;

    public FinishedRecordsCleaner(TableReservationRepository reservationRepository,
            DineInOrderRepository dineInOrderRepository,
            DineInOrderItemRepository dineInOrderItemRepository) {
        this.reservationRepository = reservationRepository;
        this.dineInOrderRepository = dineInOrderRepository;
        this.dineInOrderItemRepository = dineInOrderItemRepository;
    }

    /** ทุกชั่วโมง นาทีที่ 7 (เวลาไทย) — ข้อมูลหายภายใน 24–25 ชั่วโมงหลังจบ */
    @Scheduled(cron = "0 7 * * * *", zone = "Asia/Bangkok")
    public void scheduledCleanup() {
        cleanup(LocalDateTime.now());
    }

    @Transactional
    public int cleanup(LocalDateTime now) {
        LocalDateTime before = now.minus(KEEP);
        int reservations = reservationRepository.deleteByStatusesFinishedBefore(FINISHED_RESERVATION_STATUSES, before);
        int items = dineInOrderItemRepository.deleteItemsOfFinishedBefore(before);
        int rounds = dineInOrderRepository.deleteFinishedBefore(before);
        if (reservations + rounds > 0)
            log.info("ลบข้อมูลที่จบแล้วเกิน 24 ชม.: การจอง {} · รอบทานที่ร้าน {} (รายการ {})", reservations, rounds, items);
        return reservations + rounds;
    }
}
