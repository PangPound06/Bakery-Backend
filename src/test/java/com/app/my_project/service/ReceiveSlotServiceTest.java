package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ReceiveSlotService — เวลารับสินค้าออนไลน์")
class ReceiveSlotServiceTest {

    private static final ZoneId BKK = ZoneId.of("Asia/Bangkok");

    private static ReceiveSlotService at(String localDateTime) {
        LocalDateTime now = LocalDateTime.parse(localDateTime);
        return new ReceiveSlotService(Clock.fixed(now.atZone(BKK).toInstant(), BKK));
    }

    @Nested
    @DisplayName("slots()")
    class Slots {

        @Test
        @DisplayName("ก่อนร้านเปิด → วันนี้ 10:00–19:30 ครบ + พรุ่งนี้ครบ (ทุก 30 นาที)")
        void beforeOpening() {
            List<LocalDateTime> slots = at("2026-11-15T08:00").slots();

            assertThat(slots).hasSize(40);
            assertThat(slots.get(0)).isEqualTo(LocalDateTime.parse("2026-11-15T10:00"));
            assertThat(slots.get(19)).isEqualTo(LocalDateTime.parse("2026-11-15T19:30"));
            assertThat(slots.get(20)).isEqualTo(LocalDateTime.parse("2026-11-16T10:00"));
            assertThat(slots.get(39)).isEqualTo(LocalDateTime.parse("2026-11-16T19:30"));
        }

        @Test
        @DisplayName("ระหว่างวัน → เริ่มที่ช่วงแรกที่ห่างจากตอนนี้อย่างน้อย 30 นาที")
        void midDay() {
            List<LocalDateTime> slots = at("2026-11-15T12:10").slots();

            assertThat(slots.get(0)).isEqualTo(LocalDateTime.parse("2026-11-15T13:00"));
        }

        @Test
        @DisplayName("ตรงขอบพอดี 30 นาที → เลือกช่วงนั้นได้")
        void exactLead() {
            assertThat(at("2026-11-15T12:00").slots().get(0)).isEqualTo(LocalDateTime.parse("2026-11-15T12:30"));
        }

        @Test
        @DisplayName("หลังรอบสุดท้ายของวัน → เหลือเฉพาะพรุ่งนี้")
        void afterLastSlot() {
            List<LocalDateTime> slots = at("2026-11-15T19:10").slots();

            assertThat(slots).hasSize(20).allMatch(s -> s.toLocalDate().toString().equals("2026-11-16"));
        }
    }

    @Nested
    @DisplayName("asapAvailable()")
    class Asap {

        @Test
        @DisplayName("ร้านยังไม่เปิด → เลือกเร็วที่สุดไม่ได้")
        void beforeOpen() {
            assertThat(at("2026-11-15T09:59").asapAvailable()).isFalse();
        }

        @Test
        @DisplayName("ร้านเปิดอยู่และทันรอบสุดท้าย → ได้")
        void open() {
            assertThat(at("2026-11-15T10:00").asapAvailable()).isTrue();
            assertThat(at("2026-11-15T19:00").asapAvailable()).isTrue();
        }

        @Test
        @DisplayName("เตรียมไม่ทันรอบสุดท้าย → ไม่ได้")
        void tooLate() {
            assertThat(at("2026-11-15T19:01").asapAvailable()).isFalse();
        }
    }

    @Nested
    @DisplayName("resolve()")
    class Resolve {

        @Test
        @DisplayName("asap / ว่าง ตอนร้านเปิด → empty (เร็วที่สุด)")
        void asap() {
            ReceiveSlotService svc = at("2026-11-15T11:00");
            assertThat(svc.resolve("asap")).isEmpty();
            assertThat(svc.resolve(null)).isEmpty();
            assertThat(svc.resolve(" ")).isEmpty();
        }

        @Test
        @DisplayName("asap ตอนร้านปิด → ปฏิเสธ")
        void asapWhenClosed() {
            assertThatThrownBy(() -> at("2026-11-15T21:00").resolve("asap"))
                    .isInstanceOf(ReceiveSlotService.InvalidReceiveTimeException.class);
        }

        @Test
        @DisplayName("เวลาบนช่วงที่เลือกได้ → คืนค่าเวลานั้น")
        void validSlot() {
            assertThat(at("2026-11-15T11:00").resolve("2026-11-16T15:30"))
                    .contains(LocalDateTime.parse("2026-11-16T15:30"));
        }

        @Test
        @DisplayName("เปิดหน้าค้างไว้ไม่กี่นาที (ภายใน 10 นาที) → ยังรับได้")
        void withinGrace() {
            // โหลดตอน 11:00 ได้ 11:30 เป็นช่วงแรก แล้วกดจ่ายตอน 11:05
            assertThat(at("2026-11-15T11:05").resolve("2026-11-15T11:30")).isPresent();
        }

        @Test
        @DisplayName("เวลาที่ผ่านไปแล้ว / ไม่ตรงช่วง / นอกเวลาร้าน / เกินพรุ่งนี้ / รูปแบบผิด → ปฏิเสธ")
        void invalid() {
            ReceiveSlotService svc = at("2026-11-15T11:00");
            for (String raw : List.of("2026-11-15T10:30", "2026-11-15T12:15", "2026-11-15T20:00",
                    "2026-11-15T09:30", "2026-11-17T12:00", "2026-11-14T12:00", "tomorrow", "2026-11-15T12:00:30")) {
                assertThatThrownBy(() -> svc.resolve(raw))
                        .as(raw)
                        .isInstanceOf(ReceiveSlotService.InvalidReceiveTimeException.class);
            }
        }
    }
}
