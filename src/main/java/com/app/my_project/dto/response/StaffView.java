package com.app.my_project.dto.response;

import com.app.my_project.entity.AdminEntity;

/** ข้อมูลพนักงานที่ส่งให้หน้าเว็บ (ไม่มีรหัสผ่าน) */
public record StaffView(Long id, String email, String fullname, String role, String status,
                        Long branchId, String branchName) {

    public static StaffView of(AdminEntity a, String branchName) {
        return new StaffView(a.getId(), a.getEmail(),
                a.getFullname() == null ? "" : a.getFullname(),
                a.getRole() == null ? "admin" : a.getRole(),
                a.getStatus(), a.getBranchId(), branchName);
    }
}
