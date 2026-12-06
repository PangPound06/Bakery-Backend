package com.app.my_project.notification;

/**
 * "ลูกค้าคนนี้ควรได้รับแจ้งว่ากระบวนการถึงขั้นตอนนี้แล้ว" — ถูกบันทึกหลังธุรกรรมต้นทาง commit สำเร็จ
 *
 * @param refCode เลขที่ลูกค้าเห็น (เลข order / เลขจอง)
 * @param detail  ข้อมูลประกอบสั้น ๆ: pickup/delivery ของ order หรือเลขโต๊ะของรอบทานที่ร้าน
 */
public record NotificationEvent(
        String email,
        NotificationKind kind,
        String stage,
        Long refId,
        String refCode,
        String detail) {
}
