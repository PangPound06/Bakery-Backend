package com.app.my_project.common;

import java.util.Arrays;
import java.util.Optional;

/**
 * ตำแหน่งพนักงาน (tb_admin.role) — ชื่อแสดงผลและฝ่ายอยู่ที่หน้าเว็บ (components/admin/staff/roles.ts)
 * BUSINESS_RULES.md ข้อ 13
 */
public enum StaffRole {
    // ระบบ
    OWNER("owner"),
    ADMIN("admin"),
    // ฝ่ายหน้าร้าน (Service Team)
    MANAGER("manager"),
    WAITER("waiter"),
    BARTENDER("bartender"),
    CASHIER("cashier"),
    /** ไรเดอร์ส่งของ — ทำงานกับลูกค้าโดยตรง จึงอยู่ฝ่ายหน้าร้าน */
    RIDER("rider"),
    // ฝ่ายหลังร้าน (Kitchen Team)
    CHEF("chef"),
    COMMIS_CHEF("commis_chef"),
    STEWARD("steward");

    public final String value;

    StaffRole(String value) {
        this.value = value;
    }

    public static Optional<StaffRole> parse(String value) {
        if (value == null) return Optional.empty();
        String v = value.trim().toLowerCase();
        return Arrays.stream(values()).filter(r -> r.value.equals(v)).findFirst();
    }

    /** แถวเก่าที่ role ว่างถือเป็น admin (ตรงกับที่หน้าเว็บแสดงมาตลอด) */
    public static boolean isOwner(String value) {
        return OWNER.value.equalsIgnoreCase(value == null ? null : value.trim());
    }
}
