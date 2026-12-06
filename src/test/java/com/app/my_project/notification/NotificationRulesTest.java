package com.app.my_project.notification;

import com.app.my_project.notification.NotificationRules.OrderState;
import com.app.my_project.notification.NotificationRules.Stage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static com.app.my_project.notification.NotificationKind.*;
import static org.assertj.core.api.Assertions.assertThat;

/** กติกาว่าเปลี่ยนสถานะแบบไหนต้องแจ้งลูกค้า (ใช้สถานะเดิมของระบบ ไม่สร้างใหม่) */
class NotificationRulesTest {

    private static OrderState s(String order, String payment) {
        return new OrderState(order, payment);
    }

    private static List<Stage> online(OrderState before, OrderState after) {
        return NotificationRules.forOrder("online", before, after);
    }

    @Nested
    @DisplayName("คำสั่งซื้อออนไลน์")
    class Orders {

        @Test
        @DisplayName("สร้างแถวรอจ่าย (awaiting_payment) ยังไม่แจ้ง — รอบจ่ายที่ไม่สำเร็จจะถูกลบทิ้ง")
        void newUnpaidOrder_silent() {
            assertThat(online(null, s("pending", "awaiting_payment"))).isEmpty();
        }

        @Test
        @DisplayName("แจ้งโอนแล้ว → payment_review")
        void transferSubmitted() {
            assertThat(online(s("pending", "awaiting_payment"), s("pending", "awaiting_verification")))
                    .containsExactly(new Stage(ORDER, "payment_review"));
        }

        @Test
        @DisplayName("เงินเข้า → paid")
        void paid() {
            assertThat(online(s("pending", "awaiting_payment"), s("pending", "paid")))
                    .containsExactly(new Stage(ORDER, "paid"));
        }

        @ParameterizedTest(name = "{0} → {1}")
        @CsvSource({ "pending,confirmed", "confirmed,preparing", "preparing,shipping", "shipping,delivered" })
        @DisplayName("ความคืบหน้าของร้าน แจ้งทุกขั้น")
        void progress(String from, String to) {
            assertThat(online(s(from, "paid"), s(to, "paid"))).containsExactly(new Stage(ORDER, to));
        }

        @Test
        @DisplayName("ยอดโอนถูกปฏิเสธ (failed + cancelled พร้อมกัน) แจ้งครั้งเดียว")
        void transferRejected_singleNotice() {
            assertThat(online(s("pending", "awaiting_verification"), s("cancelled", "failed")))
                    .containsExactly(new Stage(ORDER, "payment_rejected"));
        }

        @Test
        @DisplayName("ร้านยกเลิกออเดอร์ → cancelled")
        void cancelledByStore() {
            assertThat(online(s("confirmed", "paid"), s("cancelled", "paid")))
                    .containsExactly(new Stage(ORDER, "cancelled"));
        }

        @Test
        @DisplayName("บันทึกซ้ำโดยสถานะไม่เปลี่ยน ไม่แจ้งซ้ำ")
        void unchanged_silent() {
            assertThat(online(s("preparing", "paid"), s("preparing", "paid"))).isEmpty();
        }

        @Test
        @DisplayName("บิลทานที่ร้าน / POS ไม่แจ้ง")
        void nonOnline_silent() {
            assertThat(NotificationRules.forOrder("dine-in", s("pending", "awaiting_payment"), s("pending", "paid"))).isEmpty();
            assertThat(NotificationRules.forOrder("pos", null, s("confirmed", "paid"))).isEmpty();
        }
    }

    @Nested
    @DisplayName("คำขอยกเลิก/คืนเงิน")
    class CancelRequests {

        @Test
        @DisplayName("ส่งคำขอ → requested")
        void requested() {
            assertThat(online(s("confirmed", "paid"), s("cancel_requested", "paid")))
                    .containsExactly(new Stage(CANCEL_REQUEST, "requested"));
        }

        @Test
        @DisplayName("อนุมัติ → approved (ไม่แจ้งว่า order ถูกยกเลิกซ้ำ)")
        void approved() {
            assertThat(online(s("cancel_requested", "paid"), s("cancelled", "paid")))
                    .containsExactly(new Stage(CANCEL_REQUEST, "approved"));
        }

        @Test
        @DisplayName("ปฏิเสธ (กลับเป็น confirmed) → rejected ไม่ใช่ 'ร้านยืนยันออเดอร์'")
        void rejected() {
            assertThat(online(s("cancel_requested", "paid"), s("confirmed", "paid")))
                    .containsExactly(new Stage(CANCEL_REQUEST, "rejected"));
        }
    }

    @Nested
    @DisplayName("จองโต๊ะ")
    class Reservations {

        @Test
        void created_requested() {
            assertThat(NotificationRules.forReservation(null, "pending")).contains(new Stage(RESERVATION, "requested"));
        }

        @ParameterizedTest
        @CsvSource({ "pending,confirmed", "confirmed,completed", "pending,cancelled" })
        void statusChanges(String from, String to) {
            assertThat(NotificationRules.forReservation(from, to)).contains(new Stage(RESERVATION, to));
        }

        @Test
        @DisplayName("แอดมินย้อนกลับเป็น pending หรือสถานะเดิม ไม่แจ้ง")
        void revertOrSame_silent() {
            assertThat(NotificationRules.forReservation("confirmed", "pending")).isEmpty();
            assertThat(NotificationRules.forReservation("confirmed", "confirmed")).isEmpty();
        }
    }

    @Nested
    @DisplayName("รอบอาหารทานที่ร้าน")
    class DineInRounds {

        @Test
        void sentToKitchen() {
            assertThat(NotificationRules.forDineInRound(null, "pending")).contains(new Stage(DINE_IN_ROUND, "sent"));
        }

        @ParameterizedTest
        @CsvSource({ "pending,preparing,preparing", "preparing,ready,ready", "ready,completed,served", "pending,cancelled,cancelled" })
        void progress(String from, String to, String stage) {
            assertThat(NotificationRules.forDineInRound(from, to)).contains(new Stage(DINE_IN_ROUND, stage));
        }
    }
}
