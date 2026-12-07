package com.app.my_project.dto.request;

/**
 * body ของ POST /api/admin/register และ PUT /api/admin/{id}
 *
 * แก้ไข: ค่าว่าง (null) = ไม่เปลี่ยน ยกเว้น branchId ที่หน้าเว็บส่งค่าปัจจุบันมาทุกครั้ง (null = ไม่ระบุสาขา)
 */
public record StaffRequest(String email, String password, String fullname, String role, Long branchId) {

    public static final int MIN_PASSWORD = 6;
    public static final String COMPANY_DOMAIN = "@empbakery.com";

    public String normalizedEmail() {
        return email == null ? null : email.trim().toLowerCase();
    }

    public String trimmedName() {
        return fullname == null ? null : fullname.trim();
    }

    public boolean hasPassword() {
        return password != null && !password.isEmpty();
    }
}
