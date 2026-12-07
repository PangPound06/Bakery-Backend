package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.common.AuthGuard;
import com.app.my_project.dto.request.StaffRequest;
import com.app.my_project.dto.response.StaffView;
import com.app.my_project.service.StaffService;
import com.app.my_project.service.StaffService.BranchFilter;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * จัดการบัญชีพนักงาน (หน้า User Management) — กติกาสิทธิ์อยู่ที่ StaffService (BUSINESS_RULES.md ข้อ 13)
 * /api/admin/** เป็นแอดมินเท่านั้น (SecurityConfig) + AuthGuard ตรวจซ้ำ
 *
 * GET    /api/admin/page?page&size&role&search&branch   branch = all / none / {branchId}
 * GET    /api/admin/role-counts?branch=
 * GET    /api/admin/list
 * GET    /api/admin/{id}
 * POST   /api/admin/register                            { email, password, fullname, role, branchId }
 * PUT    /api/admin/{id}                                { fullname, role, branchId, password }
 * PUT    /api/admin/{id}/toggle-status
 * DELETE /api/admin/{id}
 */
@RestController
@RequestMapping("/api/admin")
public class StaffController {

    private final StaffService staff;
    private final AuthGuard authGuard;

    public StaffController(StaffService staff, AuthGuard authGuard) {
        this.staff = staff;
        this.authGuard = authGuard;
    }

    @GetMapping("/page")
    public ResponseEntity<Map<String, Object>> page(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String branch) {
        return authGuard.withAdmin(auth, actorId -> {
            Page<StaffView> result = staff.page(page, size, role, search, BranchFilter.parse(branch));
            Map<String, Object> body = new HashMap<>();
            body.put("content", result.getContent());
            body.put("page", result.getNumber());
            body.put("size", result.getSize());
            body.put("totalElements", result.getTotalElements());
            body.put("totalPages", result.getTotalPages());
            body.put("viewer", staff.viewer(actorId));
            return ApiResponse.ok(body);
        });
    }

    @GetMapping("/role-counts")
    public ResponseEntity<Map<String, Object>> counts(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(required = false) String branch) {
        return authGuard.withAdmin(auth, actorId -> {
            StaffService.Counts c = staff.counts(BranchFilter.parse(branch));
            return ApiResponse.ok(Map.of("counts", c.byRole(), "total", c.total(),
                    "byBranch", c.byBranch(), "unassigned", c.unassigned()));
        });
    }

    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String auth) {
        return authGuard.withAdmin(auth, actorId -> ApiResponse.ok(Map.of("staff", staff.all())));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(
            @RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long id) {
        return authGuard.withAdmin(auth, actorId -> staff.find(id)
                .map(v -> ApiResponse.ok(Map.of("admin", (Object) v)))
                .orElseGet(() -> ApiResponse.notFound("ไม่พบพนักงาน")));
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> create(
            @RequestHeader(value = "Authorization", required = false) String auth, @RequestBody StaffRequest request) {
        return authGuard.withAdmin(auth, actorId -> respond(staff.create(actorId, request), "เพิ่มพนักงานสำเร็จ"));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long id, @RequestBody StaffRequest request) {
        return authGuard.withAdmin(auth, actorId -> respond(staff.update(actorId, id, request), "บันทึกข้อมูลสำเร็จ"));
    }

    @PutMapping("/{id}/toggle-status")
    public ResponseEntity<Map<String, Object>> toggleStatus(
            @RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long id) {
        return authGuard.withAdmin(auth, actorId -> respond(staff.toggleStatus(actorId, id), "เปลี่ยนสถานะสำเร็จ"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(
            @RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long id) {
        return authGuard.withAdmin(auth, actorId -> respond(staff.delete(actorId, id), "ลบบัญชีสำเร็จ"));
    }

    static ResponseEntity<Map<String, Object>> respond(StaffService.Result r, String okMessage) {
        return switch (r.outcome()) {
            case OK -> ApiResponse.ok(okMessage, Map.of("admin", StaffView.of(r.staff(), null)));
            case NOT_FOUND -> ApiResponse.notFound("ไม่พบพนักงาน");
            case INVALID -> ApiResponse.badRequest(r.message());
            case EMAIL_TAKEN -> ApiResponse.badRequest("อีเมลนี้ถูกใช้งานแล้ว");
            case BRANCH_NOT_FOUND -> ApiResponse.badRequest("ไม่พบสาขาที่เลือก");
            case FORBIDDEN -> ApiResponse.error(HttpStatus.FORBIDDEN,
                    "จัดการได้เฉพาะบัญชีของตัวเอง — การเพิ่มพนักงาน เปลี่ยนตำแหน่ง/สาขา และเปิด/ปิดใช้ ทำได้เฉพาะ Owner");
            case OWNER_UNIQUE -> ApiResponse.error(HttpStatus.CONFLICT, "Owner มีได้คนเดียว — ตั้งบัญชีอื่นเป็น Owner ไม่ได้");
            case OWNER_PROTECTED -> ApiResponse.error(HttpStatus.CONFLICT,
                    "บัญชี Owner ลบหรือปิดใช้ไม่ได้ (Owner ต้องเปลี่ยนเป็นตำแหน่งอื่นก่อนจึงลบบัญชีตัวเองได้)");
        };
    }
}
