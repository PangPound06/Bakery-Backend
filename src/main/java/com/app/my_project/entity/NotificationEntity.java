package com.app.my_project.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Locale;
import com.app.my_project.common.NotificationEvent;

/**
 * การแจ้งเตือนหนึ่งรายการของลูกค้า — เก็บแค่ชนิดกระบวนการ + ขั้นตอน ข้อความสองภาษาสร้างที่หน้าเว็บ
 *
 * คอลัมน์สร้างจาก db/2026-12-notifications.sql (ddl-auto=none)
 */
@Entity
@Table(name = "tb_notification")
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false, length = 30)
    private String kind;

    @Column(nullable = false, length = 30)
    private String stage;

    @Column(name = "ref_id")
    private Long refId;

    @Column(name = "ref_code", length = 50)
    private String refCode;

    @Column(length = 50)
    private String detail;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public static NotificationEntity from(NotificationEvent e, LocalDateTime now) {
        NotificationEntity n = new NotificationEntity();
        n.email = normalizeEmail(e.email());
        n.kind = e.kind().code();
        n.stage = e.stage();
        n.refId = e.refId();
        n.refCode = e.refCode();
        n.detail = e.detail();
        n.createdAt = now;
        return n;
    }

    /** email เก็บและค้นเป็นตัวพิมพ์เล็กเสมอ — ระบบเทียบ email แบบไม่สนตัวพิมพ์ */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isRead() { return readAt != null; }
    public void markRead(LocalDateTime when) { if (readAt == null) readAt = when; }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getKind() { return kind; }
    public String getStage() { return stage; }
    public Long getRefId() { return refId; }
    public String getRefCode() { return refCode; }
    public String getDetail() { return detail; }
    public LocalDateTime getReadAt() { return readAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
