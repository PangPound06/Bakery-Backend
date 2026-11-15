package com.app.my_project.service;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * เวลาที่ลูกค้าออนไลน์เลือกรับสินค้าได้ (ทั้งมารับที่ร้านและให้ส่ง)
 *
 *  - วันนี้และพรุ่งนี้ ทุก 30 นาที ช่วงเวลาร้านเปิด 10:00–19:30 (ร้านปิด 20:00)
 *  - ต้องห่างจากตอนนี้อย่างน้อย 30 นาที ให้ครัวมีเวลาเตรียม
 *  - "เร็วที่สุด" เลือกได้เฉพาะตอนร้านเปิดและยังทันก่อนรอบสุดท้ายของวัน
 *
 * หน้าเว็บได้รายการเวลาจาก slots() ไปแสดง แต่ค่าที่ส่งกลับมาต้องผ่าน resolve() เสมอ (ห้ามเชื่อ client)
 */
@Service
public class ReceiveSlotService {

    public static final LocalTime OPEN = LocalTime.of(10, 0);
    public static final LocalTime CLOSE = LocalTime.of(20, 0);
    public static final Duration STEP = Duration.ofMinutes(30);
    /** รอบสุดท้ายที่รับได้ = ก่อนร้านปิดหนึ่งช่วง */
    public static final LocalTime LAST_SLOT = CLOSE.minus(STEP);
    /** เวลาเตรียมของขั้นต่ำ */
    public static final Duration LEAD = Duration.ofMinutes(30);
    /** เผื่อลูกค้าเปิดหน้าค้างไว้ก่อนกดจ่ายไม่กี่นาที — เวลาที่เพิ่งเลยขอบไม่ถูกปฏิเสธทันที */
    static final Duration GRACE = Duration.ofMinutes(10);
    /** วันนี้ + พรุ่งนี้ */
    public static final int DAYS = 2;

    private final Clock clock;

    public ReceiveSlotService(Clock clock) {
        this.clock = clock;
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock).withSecond(0).withNano(0);
    }

    /** ตอนนี้เลือก "เร็วที่สุด" ได้ไหม */
    public boolean asapAvailable() {
        LocalDateTime now = now();
        LocalDate today = now.toLocalDate();
        return !now.isBefore(today.atTime(OPEN)) && !now.plus(LEAD).isAfter(today.atTime(LAST_SLOT));
    }

    /** เวลาที่เลือกได้ทั้งหมด เรียงจากเร็วไปช้า */
    public List<LocalDateTime> slots() {
        LocalDateTime now = now();
        LocalDateTime earliest = now.plus(LEAD);
        List<LocalDateTime> result = new ArrayList<>();
        for (int d = 0; d < DAYS; d++) {
            LocalDate date = now.toLocalDate().plusDays(d);
            for (LocalTime t = OPEN; !t.isAfter(LAST_SLOT); t = t.plus(STEP)) {
                LocalDateTime slot = date.atTime(t);
                if (!slot.isBefore(earliest))
                    result.add(slot);
            }
        }
        return result;
    }

    /**
     * ตรวจเวลาที่ลูกค้าส่งมา
     *
     * @param raw null / "" / "asap" = เร็วที่สุด, อย่างอื่น = "yyyy-MM-ddTHH:mm"
     * @return empty = เร็วที่สุด
     * @throws InvalidReceiveTimeException เลือกเวลานี้ไม่ได้ (ข้อความบอกลูกค้าได้เลย)
     */
    public Optional<LocalDateTime> resolve(String raw) {
        if (raw == null || raw.isBlank() || "asap".equalsIgnoreCase(raw.trim())) {
            if (!asapAvailable())
                throw new InvalidReceiveTimeException("ตอนนี้ร้านยังไม่เปิดรับแบบเร็วที่สุด กรุณาเลือกเวลารับสินค้า");
            return Optional.empty();
        }

        LocalDateTime at;
        try {
            at = LocalDateTime.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidReceiveTimeException("เวลารับสินค้าไม่ถูกต้อง กรุณาเลือกใหม่");
        }
        if (!isSlot(at))
            throw new InvalidReceiveTimeException("เวลานี้เลือกไม่ได้แล้ว กรุณาเลือกเวลารับสินค้าใหม่");
        return Optional.of(at);
    }

    /** อยู่บนช่วง 30 นาที ในเวลาร้านเปิด ภายในวันที่เปิดให้เลือก และยังไม่ผ่านไป */
    private boolean isSlot(LocalDateTime at) {
        LocalDateTime now = now();
        LocalTime time = at.toLocalTime();
        boolean onGrid = time.getSecond() == 0 && time.getNano() == 0
                && time.getMinute() % STEP.toMinutes() == 0;
        boolean inHours = !time.isBefore(OPEN) && !time.isAfter(LAST_SLOT);
        LocalDate date = at.toLocalDate();
        boolean inDays = !date.isBefore(now.toLocalDate()) && date.isBefore(now.toLocalDate().plusDays(DAYS));
        boolean notPast = !at.isBefore(now.plus(LEAD).minus(GRACE));
        return onGrid && inHours && inDays && notPast;
    }

    /** เลือกเวลานี้ไม่ได้ — ตอบ 400 พร้อมข้อความ */
    public static class InvalidReceiveTimeException extends RuntimeException {
        public InvalidReceiveTimeException(String message) {
            super(message);
        }
    }
}
