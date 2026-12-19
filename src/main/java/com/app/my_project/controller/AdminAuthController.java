package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.common.AuthValidation;
import com.app.my_project.common.LoginRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.repository.AdminRepository;
import com.app.my_project.service.JwtService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.app.my_project.common.PasswordHashing;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * เข้าสู่ระบบหลังร้าน — การจัดการบัญชีพนักงานอยู่ที่ StaffController
 *
 * แก้ไขจากเดิม:
 * - ลบ @CrossOrigin (ใช้ SecurityConfig จัดการ)
 * - ลบ helper getAdminIdFromToken/isAdmin (ย้ายไป JwtService)
 * - generateToken ใส่ role claim "ADMIN"
 * - ใช้ ApiResponse + AuthGuard → โค้ดสั้นลงครึ่งหนึ่ง
 * - ใช้ constructor injection
 * - เปลี่ยน e.printStackTrace → SLF4J logger
 */
@RestController
@RequestMapping("/api/admin")
public class AdminAuthController {

    private final AdminRepository adminRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginRateLimiter loginRateLimiter;

    public AdminAuthController(AdminRepository adminRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            LoginRateLimiter loginRateLimiter) {
        this.adminRepository = adminRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginRateLimiter = loginRateLimiter;
    }

    // ─── Helper ─────────────────────────────────────────────────────────
    private Map<String, Object> buildAdminData(AdminEntity admin) {
        Map<String, Object> data = new HashMap<>();
        data.put("id", admin.getId());
        data.put("email", admin.getEmail());
        data.put("fullname", admin.getFullname() != null ? admin.getFullname() : "");
        data.put("role", admin.getRole() != null ? admin.getRole() : "admin");
        data.put("status", admin.getStatus());
        data.put("branchId", admin.getBranchId());
        return data;
    }

    // LOGIN ADMIN
    @PostMapping("/login")
    public ResponseEntity<?> loginAdmin(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        String password = request.get("password");

        if (email == null || password == null || email.isEmpty() || password.isEmpty()) {
            return ApiResponse.badRequest("กรุณากรอกอีเมลและรหัสผ่าน");
        }
        email = email.trim();

        // ── validate รูปแบบ/ความยาว ──
        if (!AuthValidation.withinLength(email, AuthValidation.MAX_EMAIL_LEN)
                || !AuthValidation.withinLength(password, AuthValidation.MAX_PASSWORD_LEN)) {
            return ApiResponse.badRequest("อีเมลหรือรหัสผ่านยาวเกินกำหนด");
        }
        if (!AuthValidation.isValidEmailFormat(email)) {
            return ApiResponse.badRequest("รูปแบบอีเมลไม่ถูกต้อง");
        }

        if (!email.toLowerCase().endsWith("@empbakery.com")) {
            return ApiResponse.badRequest("กรุณาใช้อีเมลของบริษัท (@empbakery.com)");
        }

        // ── rate limit ต่อ IP (กัน brute-force) ──
        String clientKey = clientIp();
        if (loginRateLimiter.isBlocked(clientKey)) {
            long retry = loginRateLimiter.retryAfterSeconds(clientKey);
            return ApiResponse.error(HttpStatus.TOO_MANY_REQUESTS,
                    "พยายามเข้าสู่ระบบบ่อยเกินไป กรุณาลองใหม่ใน " + retry + " วินาที");
        }

        Optional<AdminEntity> adminOpt = adminRepository.findByEmailIgnoreCase(email);
        if (adminOpt.isEmpty() || !passwordEncoder.matches(password, adminOpt.get().getPassword())) {
            loginRateLimiter.recordFailure(clientKey);
            return ApiResponse.badRequest("อีเมลหรือรหัสผ่านไม่ถูกต้อง");
        }

        AdminEntity admin = adminOpt.get();
        if (!"active".equals(admin.getStatus())) {
            return ApiResponse.badRequest("บัญชีของคุณถูกระงับการใช้งาน");
        }

        loginRateLimiter.reset(clientKey);
        PasswordHashing.upgradeIfNeeded(passwordEncoder, password, admin.getPassword(), hash -> {
            admin.setPassword(hash);
            adminRepository.save(admin);
        });
        // ✅ สร้าง token พร้อม role="ADMIN"
        String token = jwtService.generateToken(admin.getId(), JwtService.ROLE_ADMIN);

        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("userType", "admin");
        data.put("redirectUrl", "/admin/dashboard");
        data.put("user", buildAdminData(admin));
        return ApiResponse.ok("เข้าสู่ระบบสำเร็จ", data);
    }

    /** ดึง client IP จาก request ปัจจุบัน (รองรับ proxy ผ่าน X-Forwarded-For) */
    private String clientIp() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null)
            return "unknown";
        HttpServletRequest req = attrs.getRequest();
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
