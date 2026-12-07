package com.app.my_project.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import com.app.my_project.common.NotificationKind;

/**
 * กติกาว่าการเปลี่ยนสถานะแบบไหนต้องแจ้งลูกค้า และแจ้งว่าถึงขั้นตอนอะไร — เป็นฟังก์ชันล้วน ไม่แตะฐานข้อมูล
 *
 * ใช้สถานะที่มีอยู่แล้วในระบบ ไม่สร้างสถานะใหม่ ส่วนเลขขั้นตอน (1/5, 2/5 …) และข้อความ ให้หน้าเว็บจัดการ
 * before = null หมายถึงแถวเพิ่งถูกสร้าง
 */
public final class NotificationRules {

    private NotificationRules() {}

    /** สถานะ order/payment ณ ขณะหนึ่ง */
    public record OrderState(String orderStatus, String paymentStatus) {}

    /** ขั้นตอนที่ต้องแจ้ง (ชนิดกระบวนการ + ชื่อขั้นตอน) */
    public record Stage(NotificationKind kind, String name) {}

    static final String ONLINE = "online";
    static final String CANCEL_REQUESTED = "cancel_requested";
    private static final Set<String> ORDER_PROGRESS = Set.of("confirmed", "preparing", "shipping", "delivered");
    private static final Set<String> RESERVATION_STAGES = Set.of("confirmed", "completed", "cancelled");
    private static final Set<String> ROUND_PROGRESS = Set.of("preparing", "ready", "cancelled");

    /**
     * คำสั่งซื้อออนไลน์ (บิลทานที่ร้าน / POS ไม่แจ้ง — ลูกค้าอยู่หน้าร้าน)
     *
     * ชำระเงิน: แจ้งโอนแล้ว → payment_review · เงินเข้า → paid · ยอดโอนถูกปฏิเสธ → payment_rejected
     * ความคืบหน้า: confirmed → preparing → shipping → delivered · ถูกยกเลิก → cancelled
     * คำขอยกเลิก: ส่งคำขอ → requested · อนุมัติ → approved · ปฏิเสธ (กลับเป็น confirmed) → rejected
     */
    public static List<Stage> forOrder(String orderType, OrderState before, OrderState after) {
        if (!ONLINE.equalsIgnoreCase(orderType) || after == null)
            return List.of();
        String prevPayment = before == null ? null : before.paymentStatus();
        String prevOrder = before == null ? null : before.orderStatus();
        List<Stage> stages = new ArrayList<>();

        boolean paymentRejected = false;
        if (!Objects.equals(prevPayment, after.paymentStatus())) {
            switch (String.valueOf(after.paymentStatus())) {
                case "awaiting_verification" -> stages.add(order("payment_review"));
                case "paid" -> stages.add(order("paid"));
                case "failed" -> {
                    stages.add(order("payment_rejected"));
                    paymentRejected = true;
                }
                default -> { }
            }
        }

        if (!Objects.equals(prevOrder, after.orderStatus()))
            orderStatusStage(prevOrder, after.orderStatus(), paymentRejected).ifPresent(stages::add);
        return stages;
    }

    private static Optional<Stage> orderStatusStage(String prev, String next, boolean paymentRejected) {
        boolean wasCancelRequest = CANCEL_REQUESTED.equals(prev);
        if (CANCEL_REQUESTED.equals(next))
            return Optional.of(cancel("requested"));
        if ("cancelled".equals(next)) {
            if (paymentRejected)
                return Optional.empty(); // แจ้ง payment_rejected ไปแล้ว ไม่ซ้ำ
            return Optional.of(wasCancelRequest ? cancel("approved") : order("cancelled"));
        }
        if (wasCancelRequest && "confirmed".equals(next))
            return Optional.of(cancel("rejected"));
        return ORDER_PROGRESS.contains(next) ? Optional.of(order(next)) : Optional.empty();
    }

    /** จองโต๊ะ: สร้างใหม่ → requested · confirmed · completed · cancelled */
    public static Optional<Stage> forReservation(String before, String after) {
        if (after == null || after.equals(before))
            return Optional.empty();
        if (before == null)
            return "pending".equals(after) ? Optional.of(reservation("requested")) : Optional.empty();
        return RESERVATION_STAGES.contains(after) ? Optional.of(reservation(after)) : Optional.empty();
    }

    /** รอบอาหารทานที่ร้าน: ส่งเข้าครัว → sent · preparing · ready · เสิร์ฟแล้ว (completed) → served · cancelled */
    public static Optional<Stage> forDineInRound(String before, String after) {
        if (after == null || after.equals(before))
            return Optional.empty();
        if (before == null)
            return "pending".equals(after) ? Optional.of(round("sent")) : Optional.empty();
        if ("completed".equals(after))
            return Optional.of(round("served"));
        return ROUND_PROGRESS.contains(after) ? Optional.of(round(after)) : Optional.empty();
    }

    private static Stage order(String name) { return new Stage(NotificationKind.ORDER, name); }
    private static Stage cancel(String name) { return new Stage(NotificationKind.CANCEL_REQUEST, name); }
    private static Stage reservation(String name) { return new Stage(NotificationKind.RESERVATION, name); }
    private static Stage round(String name) { return new Stage(NotificationKind.DINE_IN_ROUND, name); }
}
