package com.app.my_project.notification;

/** กระบวนการที่แจ้งเตือนลูกค้า — ค่า {@link #code()} คือสิ่งที่เก็บใน tb_notification.kind และส่งให้หน้าเว็บ */
public enum NotificationKind {
    ORDER("order"),
    CANCEL_REQUEST("cancel_request"),
    RESERVATION("reservation"),
    DINE_IN_ROUND("dine_in_round");

    private final String code;

    NotificationKind(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
