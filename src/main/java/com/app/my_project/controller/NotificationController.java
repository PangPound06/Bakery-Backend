package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.common.CurrentUser;
import com.app.my_project.entity.NotificationEntity;
import com.app.my_project.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * การแจ้งเตือนของลูกค้าที่ login — เห็นและแก้ได้เฉพาะของตัวเองเสมอ
 *
 * หน้าเว็บเรียก GET ทุก 15 วินาทีขณะเปิดหน้าอยู่ (ได้ทั้งรายการและจำนวนยังไม่อ่านในครั้งเดียว)
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notifications;
    private final CurrentUser currentUser;

    public NotificationController(NotificationService notifications, CurrentUser currentUser) {
        this.notifications = notifications;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String auth) {
        return asCustomer(auth, email -> {
            List<Map<String, Object>> items = notifications.latest(email).stream()
                    .map(NotificationController::toJson)
                    .toList();
            return ApiResponse.ok(Map.of("notifications", items, "unread", notifications.unreadCount(email)));
        });
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Map<String, Object>> markRead(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long id) {
        return asCustomer(auth, email -> notifications.markRead(email, id)
                ? ApiResponse.ok(Map.of("unread", notifications.unreadCount(email)))
                : ApiResponse.notFound("ไม่พบการแจ้งเตือน"));
    }

    @PostMapping("/read-all")
    public ResponseEntity<Map<String, Object>> markAllRead(
            @RequestHeader(value = "Authorization", required = false) String auth) {
        return asCustomer(auth, email -> {
            notifications.markAllRead(email);
            return ApiResponse.ok(Map.of("unread", 0L));
        });
    }

    /** ต้องเป็นลูกค้าที่ login — แอดมินหรือไม่มี token ได้ 401 */
    private ResponseEntity<Map<String, Object>> asCustomer(
            String auth, Function<String, ResponseEntity<Map<String, Object>>> handler) {
        return currentUser.customerEmail(auth).map(handler).orElseGet(ApiResponse::unauthorized);
    }

    static Map<String, Object> toJson(NotificationEntity n) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", n.getId());
        m.put("kind", n.getKind());
        m.put("stage", n.getStage());
        m.put("refId", n.getRefId());
        m.put("refCode", n.getRefCode());
        m.put("detail", n.getDetail());
        m.put("read", n.isRead());
        // ใส่ offset ให้ชัด (แอปตั้งโซนเวลา Asia/Bangkok ไว้) — หน้าเว็บแปลงเวลาได้ถูกไม่ว่าเครื่องอยู่โซนไหน
        m.put("createdAt", n.getCreatedAt() == null ? null
                : n.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime().toString());
        return m;
    }
}
