package com.app.my_project.service;

import com.app.my_project.common.StaffRole;
import com.app.my_project.dto.request.StaffRequest;
import com.app.my_project.dto.response.StaffView;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.AdminRepository;
import com.app.my_project.repository.StoreBranchRepository;
import com.app.my_project.repository.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * จัดการบัญชีพนักงาน (tb_admin) — BUSINESS_RULES.md ข้อ 13
 *
 * - Owner มีได้คนเดียว: ไม่มีใครถูกตั้ง/เพิ่มเป็น Owner ผ่านระบบได้
 * - Owner จัดการได้ทุกคน (เพิ่ม · แก้ตำแหน่ง/สาขา · เปิด/ปิดใช้ · ลบ)
 * - ตำแหน่งอื่นจัดการได้แค่บัญชีตัวเอง (แก้ชื่อ/รหัสผ่าน · ลบบัญชีตัวเอง)
 * - บัญชี Owner ลบหรือปิดใช้ไม่ได้ — Owner จะลบบัญชีตัวเองต้องเปลี่ยนเป็นตำแหน่งอื่นก่อน
 * - รหัสผ่านเปลี่ยนได้เฉพาะเจ้าของบัญชี
 */
@Service
public class StaffService {

    public enum Outcome { OK, NOT_FOUND, INVALID, EMAIL_TAKEN, FORBIDDEN, OWNER_UNIQUE, OWNER_PROTECTED, BRANCH_NOT_FOUND }

    public record Result(Outcome outcome, AdminEntity staff, String message) {
        public static Result ok(AdminEntity staff) { return new Result(Outcome.OK, staff, null); }
        public static Result of(Outcome outcome) { return new Result(outcome, null, null); }
        public static Result invalid(String message) { return new Result(Outcome.INVALID, null, message); }
    }

    /** ผู้ใช้หน้าจอ — หน้าเว็บใช้ซ่อน/แสดงปุ่มตามสิทธิ์ (backend ตรวจซ้ำทุกคำขอ) */
    public record Viewer(Long id, boolean owner) {}

    /** กรองตามสาขา: ทุกสาขา / สาขาหนึ่ง / ยังไม่ระบุสาขา */
    public record BranchFilter(Long branchId, boolean unassigned) {
        public static final BranchFilter ALL = new BranchFilter(null, false);

        /** "all" หรือว่าง = ทุกสาขา · "none" = ยังไม่ระบุ · ตัวเลข = id สาขา · ค่าอื่น = ทุกสาขา */
        public static BranchFilter parse(String value) {
            if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) return ALL;
            if ("none".equalsIgnoreCase(value)) return new BranchFilter(null, true);
            try {
                return new BranchFilter(Long.parseLong(value.trim()), false);
            } catch (NumberFormatException e) {
                return ALL;
            }
        }
    }

    public record Counts(Map<String, Long> byRole, long total, Map<Long, Long> byBranch, long unassigned) {}

    private static final String ACTIVE = "active";
    private static final String INACTIVE = "inactive";

    private final AdminRepository admins;
    private final UserRepository users;
    private final StoreBranchRepository branches;
    private final BCryptPasswordEncoder passwordEncoder;

    public StaffService(AdminRepository admins, UserRepository users, StoreBranchRepository branches,
                        BCryptPasswordEncoder passwordEncoder) {
        this.admins = admins;
        this.users = users;
        this.branches = branches;
        this.passwordEncoder = passwordEncoder;
    }

    // ── อ่าน ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Viewer viewer(Long actorId) {
        return new Viewer(actorId, activeActor(actorId).map(a -> StaffRole.isOwner(a.getRole())).orElse(false));
    }

    @Transactional(readOnly = true)
    public Page<StaffView> page(int page, int size, String role, String search, BranchFilter branch) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), size < 1 ? 10 : Math.min(size, 100),
                Sort.by(Sort.Direction.ASC, AdminEntity::getId));
        Map<Long, String> names = branchNames();
        return admins.findAll(spec(role, search, branch), pageable)
                .map(a -> StaffView.of(a, names.get(a.getBranchId())));
    }

    @Transactional(readOnly = true)
    public List<StaffView> all() {
        Map<Long, String> names = branchNames();
        return admins.findAll().stream().map(a -> StaffView.of(a, names.get(a.getBranchId()))).toList();
    }

    @Transactional(readOnly = true)
    public Optional<StaffView> find(Long id) {
        return admins.findById(id).map(a -> StaffView.of(a, branchNames().get(a.getBranchId())));
    }

    /** จำนวนต่อบทบาท (ในสาขาที่เลือก) + จำนวนต่อสาขา (ทั้งร้าน) */
    @Transactional(readOnly = true)
    public Counts counts(BranchFilter branch) {
        List<Object[]> roleRows = branch.unassigned() ? admins.countGroupedByRoleWithoutBranch()
                : branch.branchId() != null ? admins.countGroupedByRoleInBranch(branch.branchId())
                : admins.countGroupedByRole();
        Map<String, Long> byRole = new LinkedHashMap<>();
        roleRows.forEach(r -> byRole.put(String.valueOf(r[0]), ((Number) r[1]).longValue()));

        Map<Long, Long> byBranch = new LinkedHashMap<>();
        long unassigned = 0;
        for (Object[] r : admins.countGroupedByBranch()) {
            long n = ((Number) r[1]).longValue();
            if (r[0] == null) unassigned = n;
            else byBranch.put(((Number) r[0]).longValue(), n);
        }
        long total = byRole.values().stream().mapToLong(Long::longValue).sum();
        return new Counts(byRole, total, byBranch, unassigned);
    }

    /** ดู/แก้โปรไฟล์ (/api/admin/profile/{email}) ได้เฉพาะเจ้าของบัญชีหรือ Owner */
    @Transactional(readOnly = true)
    public boolean canManageProfile(Long actorId, String email) {
        return activeActor(actorId)
                .map(a -> a.getEmail().equalsIgnoreCase(email) || StaffRole.isOwner(a.getRole()))
                .orElse(false);
    }

    // ── เขียน ────────────────────────────────────────────────────

    @Transactional
    public Result create(Long actorId, StaffRequest req) {
        if (!isOwner(activeActor(actorId))) return Result.of(Outcome.FORBIDDEN);

        String email = req.normalizedEmail();
        if (email == null || email.isEmpty() || !req.hasPassword())
            return Result.invalid("กรุณากรอกอีเมลและรหัสผ่าน");
        if (!email.endsWith(StaffRequest.COMPANY_DOMAIN))
            return Result.invalid("อีเมลพนักงานต้องลงท้ายด้วย " + StaffRequest.COMPANY_DOMAIN);
        if (req.password().length() < StaffRequest.MIN_PASSWORD)
            return Result.invalid("รหัสผ่านต้องมีอย่างน้อย " + StaffRequest.MIN_PASSWORD + " ตัวอักษร");
        if (req.trimmedName() == null || req.trimmedName().isEmpty())
            return Result.invalid("กรุณากรอกชื่อ-นามสกุล");
        Optional<StaffRole> role = StaffRole.parse(req.role());
        if (role.isEmpty()) return Result.invalid("ตำแหน่งไม่ถูกต้อง");
        if (role.get() == StaffRole.OWNER) return Result.of(Outcome.OWNER_UNIQUE);
        if (!branchExists(req.branchId())) return Result.of(Outcome.BRANCH_NOT_FOUND);
        if (admins.existsByEmail(email) || users.existsByEmail(email)) return Result.of(Outcome.EMAIL_TAKEN);

        AdminEntity staff = new AdminEntity();
        staff.setEmail(email);
        staff.setPassword(passwordEncoder.encode(req.password()));
        staff.setFullname(req.trimmedName());
        staff.setRole(role.get().value);
        staff.setBranchId(req.branchId());
        staff.setStatus(ACTIVE);
        return Result.ok(admins.save(staff));
    }

    @Transactional
    public Result update(Long actorId, Long id, StaffRequest req) {
        Optional<AdminEntity> actor = activeActor(actorId);
        Optional<AdminEntity> found = admins.findById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);
        AdminEntity target = found.get();
        boolean self = actor.map(a -> a.getId().equals(target.getId())).orElse(false);
        boolean owner = isOwner(actor);
        if (!self && !owner) return Result.of(Outcome.FORBIDDEN);

        // ตรวจทุกข้อก่อนแก้ entity (entity ที่โหลดใน transaction ถูกบันทึกเองตอน commit แม้ไม่เรียก save)
        boolean roleChanges = req.role() != null && !req.role().trim().equalsIgnoreCase(roleOf(target));
        Optional<StaffRole> role = roleChanges ? StaffRole.parse(req.role()) : Optional.empty();
        if (roleChanges) {
            if (role.isEmpty()) return Result.invalid("ตำแหน่งไม่ถูกต้อง");
            if (role.get() == StaffRole.OWNER) return Result.of(Outcome.OWNER_UNIQUE);   // ห้ามมี Owner เพิ่ม
            if (!owner) return Result.of(Outcome.FORBIDDEN);
        }
        boolean branchChanges = !Objects.equals(req.branchId(), target.getBranchId());
        if (branchChanges) {
            if (!owner) return Result.of(Outcome.FORBIDDEN);
            if (!branchExists(req.branchId())) return Result.of(Outcome.BRANCH_NOT_FOUND);
        }
        if (req.hasPassword()) {
            if (!self) return Result.of(Outcome.FORBIDDEN);                             // รหัสผ่าน: เจ้าของบัญชีเท่านั้น
            if (req.password().length() < StaffRequest.MIN_PASSWORD)
                return Result.invalid("รหัสผ่านต้องมีอย่างน้อย " + StaffRequest.MIN_PASSWORD + " ตัวอักษร");
        }
        String name = req.trimmedName();
        if (name != null && name.isEmpty()) return Result.invalid("กรุณากรอกชื่อ-นามสกุล");

        role.ifPresent(r -> target.setRole(r.value));
        if (branchChanges) target.setBranchId(req.branchId());
        if (req.hasPassword()) target.setPassword(passwordEncoder.encode(req.password()));
        if (name != null) target.setFullname(name);
        return Result.ok(admins.save(target));
    }

    /** เปิด/ปิดใช้บัญชี — Owner เท่านั้น และบัญชี Owner ปิดไม่ได้ */
    @Transactional
    public Result toggleStatus(Long actorId, Long id) {
        if (!isOwner(activeActor(actorId))) return Result.of(Outcome.FORBIDDEN);
        Optional<AdminEntity> found = admins.findById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);
        AdminEntity target = found.get();
        if (StaffRole.isOwner(target.getRole())) return Result.of(Outcome.OWNER_PROTECTED);
        target.setStatus(ACTIVE.equals(target.getStatus()) ? INACTIVE : ACTIVE);
        return Result.ok(admins.save(target));
    }

    /** ลบบัญชี — ตัวเอง หรือ Owner ลบคนอื่น · บัญชี Owner ลบไม่ได้ */
    @Transactional
    public Result delete(Long actorId, Long id) {
        Optional<AdminEntity> actor = activeActor(actorId);
        Optional<AdminEntity> found = admins.findById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);
        AdminEntity target = found.get();
        if (StaffRole.isOwner(target.getRole())) return Result.of(Outcome.OWNER_PROTECTED);
        boolean self = actor.map(a -> a.getId().equals(target.getId())).orElse(false);
        if (!self && !isOwner(actor)) return Result.of(Outcome.FORBIDDEN);
        admins.delete(target);
        return Result.ok(target);
    }

    // ── ภายใน ────────────────────────────────────────────────────

    /** ผู้กระทำต้องยังมีบัญชีที่เปิดใช้อยู่ (token ของบัญชีที่ถูกปิดยังไม่หมดอายุ) */
    private Optional<AdminEntity> activeActor(Long actorId) {
        return actorId == null ? Optional.empty() : admins.findById(actorId).filter(a -> ACTIVE.equals(a.getStatus()));
    }

    /** แถวเก่าที่ role ว่างแสดงเป็น admin มาตลอด */
    private static String roleOf(AdminEntity a) {
        return a.getRole() == null ? StaffRole.ADMIN.value : a.getRole();
    }

    private static boolean isOwner(Optional<AdminEntity> actor) {
        return actor.map(a -> StaffRole.isOwner(a.getRole())).orElse(false);
    }

    /** ไม่ระบุสาขา (null) ใช้ได้เสมอ */
    private boolean branchExists(Long branchId) {
        return branchId == null || branches.existsById(branchId);
    }

    private Map<Long, String> branchNames() {
        return branches.findAll().stream().collect(Collectors.toMap(StoreBranchEntity::getId, StoreBranchEntity::getName));
    }

    /** เติมเงื่อนไขเฉพาะตอนมีค่า — เลี่ยง null parameter บน PostgreSQL */
    private static Specification<AdminEntity> spec(String role, String search, BranchFilter branch) {
        String roleParam = role == null || role.isBlank() || "all".equalsIgnoreCase(role) ? null : role.trim().toLowerCase();
        String like = search == null || search.isBlank() ? null : "%" + search.trim().toLowerCase() + "%";
        return (root, q, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (roleParam != null)
                where.add(cb.equal(cb.lower(cb.coalesce(root.<String>get("role"), "admin")), roleParam));
            if (like != null)
                where.add(cb.or(cb.like(cb.lower(root.<String>get("fullname")), like),
                        cb.like(cb.lower(root.<String>get("email")), like)));
            if (branch.unassigned()) where.add(cb.isNull(root.get("branchId")));
            else if (branch.branchId() != null) where.add(cb.equal(root.get("branchId"), branch.branchId()));
            return cb.and(where.toArray(new Predicate[0]));
        };
    }
}
