package com.app.my_project.service;

import com.app.my_project.dto.request.StaffRequest;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.repository.AdminRepository;
import com.app.my_project.repository.StoreBranchRepository;
import com.app.my_project.repository.UserRepository;
import com.app.my_project.service.StaffService.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** สิทธิ์จัดการบัญชีพนักงาน — BUSINESS_RULES.md ข้อ 13 */
@ExtendWith(MockitoExtension.class)
class StaffServiceTest {

    private static final long OWNER_ID = 1L;
    private static final long WAITER_ID = 2L;
    private static final long CHEF_ID = 3L;

    @Mock private AdminRepository admins;
    @Mock private UserRepository users;
    @Mock private StoreBranchRepository branches;
    @Mock private BCryptPasswordEncoder passwordEncoder;

    private StaffService service;
    private AdminEntity owner;
    private AdminEntity waiter;
    private AdminEntity chef;

    @BeforeEach
    void setUp() {
        service = new StaffService(admins, users, branches, passwordEncoder);
        owner = staff(OWNER_ID, "owner@empbakery.com", "owner");
        waiter = staff(WAITER_ID, "waiter@empbakery.com", "waiter");
        chef = staff(CHEF_ID, "chef@empbakery.com", "chef");
        lenient().when(admins.findById(OWNER_ID)).thenReturn(Optional.of(owner));
        lenient().when(admins.findById(WAITER_ID)).thenReturn(Optional.of(waiter));
        lenient().when(admins.findById(CHEF_ID)).thenReturn(Optional.of(chef));
        lenient().when(admins.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static AdminEntity staff(long id, String email, String role) {
        AdminEntity a = new AdminEntity();
        a.setId(id);
        a.setEmail(email);
        a.setFullname(role);
        a.setRole(role);
        a.setStatus("active");
        a.setPassword("hashed");
        return a;
    }

    private static StaffRequest edit(String role, Long branchId, String password) {
        return new StaffRequest(null, password, null, role, branchId);
    }

    @Nested
    @DisplayName("เพิ่มพนักงาน")
    class Create {

        private final StaffRequest rider = new StaffRequest("New@EmpBakery.com", "secret1", " ไรเดอร์ ", "rider", null);

        @Test
        @DisplayName("Owner เพิ่มพนักงานตำแหน่ง Rider ได้ (อีเมลเป็นตัวเล็ก รหัสผ่านถูก hash)")
        void ownerCreatesRider() {
            when(passwordEncoder.encode("secret1")).thenReturn("hashed!");

            StaffService.Result r = service.create(OWNER_ID, rider);

            assertThat(r.outcome()).isEqualTo(Outcome.OK);
            assertThat(r.staff().getEmail()).isEqualTo("new@empbakery.com");
            assertThat(r.staff().getRole()).isEqualTo("rider");
            assertThat(r.staff().getFullname()).isEqualTo("ไรเดอร์");
            assertThat(r.staff().getPassword()).isEqualTo("hashed!");
        }

        @Test
        @DisplayName("ตำแหน่งอื่นเพิ่มพนักงานไม่ได้")
        void nonOwnerForbidden() {
            assertThat(service.create(WAITER_ID, rider).outcome()).isEqualTo(Outcome.FORBIDDEN);
            verify(admins, never()).save(any());
        }

        @Test
        @DisplayName("✅ เพิ่มบัญชีใหม่เป็น Owner ไม่ได้ (Owner มีได้คนเดียว)")
        void cannotCreateSecondOwner() {
            StaffRequest req = new StaffRequest("x@empbakery.com", "secret1", "X", "owner", null);
            assertThat(service.create(OWNER_ID, req).outcome()).isEqualTo(Outcome.OWNER_UNIQUE);
            verify(admins, never()).save(any());
        }

        @Test
        @DisplayName("อีเมลไม่ใช่ของบริษัท / รหัสผ่านสั้น / ตำแหน่งไม่รู้จัก → INVALID")
        void invalidInput() {
            assertThat(service.create(OWNER_ID, new StaffRequest("x@gmail.com", "secret1", "X", "rider", null)).outcome())
                    .isEqualTo(Outcome.INVALID);
            assertThat(service.create(OWNER_ID, new StaffRequest("x@empbakery.com", "12345", "X", "rider", null)).outcome())
                    .isEqualTo(Outcome.INVALID);
            assertThat(service.create(OWNER_ID, new StaffRequest("x@empbakery.com", "secret1", "X", "pilot", null)).outcome())
                    .isEqualTo(Outcome.INVALID);
            verify(admins, never()).save(any());
        }

        @Test
        @DisplayName("อีเมลซ้ำ (ทั้งพนักงานและลูกค้า) → EMAIL_TAKEN")
        void duplicateEmail() {
            when(users.existsByEmail("new@empbakery.com")).thenReturn(true);
            assertThat(service.create(OWNER_ID, rider).outcome()).isEqualTo(Outcome.EMAIL_TAKEN);
        }

        @Test
        @DisplayName("สาขาที่ไม่มีอยู่ → BRANCH_NOT_FOUND")
        void unknownBranch() {
            when(branches.existsById(99L)).thenReturn(false);
            StaffRequest req = new StaffRequest("x@empbakery.com", "secret1", "X", "rider", 99L);
            assertThat(service.create(OWNER_ID, req).outcome()).isEqualTo(Outcome.BRANCH_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("แก้ไข")
    class Update {

        @Test
        @DisplayName("Owner เปลี่ยนตำแหน่ง/สาขาของคนอื่นได้")
        void ownerChangesRoleAndBranch() {
            when(branches.existsById(5L)).thenReturn(true);

            StaffService.Result r = service.update(OWNER_ID, WAITER_ID, edit("rider", 5L, null));

            assertThat(r.outcome()).isEqualTo(Outcome.OK);
            assertThat(waiter.getRole()).isEqualTo("rider");
            assertThat(waiter.getBranchId()).isEqualTo(5L);
        }

        @Test
        @DisplayName("✅ ตั้งคนอื่นเป็น Owner ไม่ได้ — แม้ Owner เป็นคนตั้ง")
        void cannotPromoteToOwner() {
            assertThat(service.update(OWNER_ID, WAITER_ID, edit("owner", null, null)).outcome())
                    .isEqualTo(Outcome.OWNER_UNIQUE);
            assertThat(service.update(WAITER_ID, WAITER_ID, edit("owner", null, null)).outcome())
                    .isEqualTo(Outcome.OWNER_UNIQUE);
            assertThat(waiter.getRole()).isEqualTo("waiter");
        }

        @Test
        @DisplayName("ตำแหน่งอื่นแก้ชื่อ/รหัสผ่านของตัวเองได้")
        void selfEditsNameAndPassword() {
            when(passwordEncoder.encode("newpass")).thenReturn("hashed-new");

            StaffService.Result r = service.update(WAITER_ID, WAITER_ID, new StaffRequest(null, "newpass", "ชื่อใหม่", "waiter", null));

            assertThat(r.outcome()).isEqualTo(Outcome.OK);
            assertThat(waiter.getFullname()).isEqualTo("ชื่อใหม่");
            assertThat(waiter.getPassword()).isEqualTo("hashed-new");
        }

        @Test
        @DisplayName("ตำแหน่งอื่นเปลี่ยนตำแหน่ง/สาขาของตัวเองไม่ได้ และไม่มีอะไรถูกแก้")
        void selfCannotChangeRoleOrBranch() {
            assertThat(service.update(WAITER_ID, WAITER_ID, new StaffRequest(null, null, "ชื่อใหม่", "manager", null)).outcome())
                    .isEqualTo(Outcome.FORBIDDEN);
            assertThat(service.update(WAITER_ID, WAITER_ID, edit("waiter", 5L, null)).outcome())
                    .isEqualTo(Outcome.FORBIDDEN);
            assertThat(waiter.getFullname()).isEqualTo("waiter");
            assertThat(waiter.getRole()).isEqualTo("waiter");
            verify(admins, never()).save(any());
        }

        @Test
        @DisplayName("แก้บัญชีของคนอื่น (ไม่ใช่ Owner) ไม่ได้")
        void cannotEditOthers() {
            assertThat(service.update(WAITER_ID, CHEF_ID, new StaffRequest(null, null, "x", null, null)).outcome())
                    .isEqualTo(Outcome.FORBIDDEN);
        }

        @Test
        @DisplayName("รหัสผ่านเปลี่ยนได้เฉพาะเจ้าของบัญชี — Owner ก็ตั้งรหัสให้คนอื่นไม่ได้")
        void passwordSelfOnly() {
            assertThat(service.update(OWNER_ID, WAITER_ID, edit("waiter", null, "newpass")).outcome())
                    .isEqualTo(Outcome.FORBIDDEN);
            verify(passwordEncoder, never()).encode(anyString());
        }

        @Test
        @DisplayName("บัญชีที่ถูกปิดใช้ทำอะไรไม่ได้แม้ token ยังไม่หมดอายุ")
        void inactiveActorForbidden() {
            owner.setStatus("inactive");
            assertThat(service.update(OWNER_ID, WAITER_ID, edit("chef", null, null)).outcome())
                    .isEqualTo(Outcome.FORBIDDEN);
        }
    }

    @Nested
    @DisplayName("ลบ / เปิด-ปิดใช้")
    class DeleteAndStatus {

        @Test
        @DisplayName("✅ บัญชี Owner ลบไม่ได้ — ทั้ง Owner เองและคนอื่น")
        void ownerAccountProtected() {
            assertThat(service.delete(OWNER_ID, OWNER_ID).outcome()).isEqualTo(Outcome.OWNER_PROTECTED);
            assertThat(service.delete(WAITER_ID, OWNER_ID).outcome()).isEqualTo(Outcome.OWNER_PROTECTED);
            verify(admins, never()).delete(any(AdminEntity.class));
        }

        @Test
        @DisplayName("Owner ที่เปลี่ยนเป็นตำแหน่งอื่นแล้ว ลบบัญชีตัวเองได้")
        void formerOwnerCanDeleteSelf() {
            owner.setRole("admin");
            assertThat(service.delete(OWNER_ID, OWNER_ID).outcome()).isEqualTo(Outcome.OK);
        }

        @Test
        @DisplayName("ลบบัญชีตัวเองได้ · ลบของคนอื่นไม่ได้ · Owner ลบคนอื่นได้")
        void deleteRules() {
            assertThat(service.delete(WAITER_ID, CHEF_ID).outcome()).isEqualTo(Outcome.FORBIDDEN);
            assertThat(service.delete(WAITER_ID, WAITER_ID).outcome()).isEqualTo(Outcome.OK);
            assertThat(service.delete(OWNER_ID, CHEF_ID).outcome()).isEqualTo(Outcome.OK);
            verify(admins).delete(waiter);
            verify(admins).delete(chef);
        }

        @Test
        @DisplayName("เปิด/ปิดใช้: Owner เท่านั้น และปิดบัญชี Owner ไม่ได้")
        void toggleStatusRules() {
            assertThat(service.toggleStatus(WAITER_ID, CHEF_ID).outcome()).isEqualTo(Outcome.FORBIDDEN);
            assertThat(service.toggleStatus(OWNER_ID, OWNER_ID).outcome()).isEqualTo(Outcome.OWNER_PROTECTED);
            assertThat(service.toggleStatus(OWNER_ID, CHEF_ID).outcome()).isEqualTo(Outcome.OK);
            assertThat(chef.getStatus()).isEqualTo("inactive");
        }
    }

    @Test
    @DisplayName("โปรไฟล์: ตัวเองหรือ Owner เท่านั้น")
    void profileAccess() {
        assertThat(service.canManageProfile(WAITER_ID, "WAITER@empbakery.com")).isTrue();
        assertThat(service.canManageProfile(WAITER_ID, "chef@empbakery.com")).isFalse();
        assertThat(service.canManageProfile(OWNER_ID, "chef@empbakery.com")).isTrue();
    }

    @Test
    @DisplayName("ตัวกรองสาขา: all / none / id / ค่าแปลก")
    void branchFilterParse() {
        assertThat(StaffService.BranchFilter.parse(null)).isEqualTo(StaffService.BranchFilter.ALL);
        assertThat(StaffService.BranchFilter.parse("none").unassigned()).isTrue();
        assertThat(StaffService.BranchFilter.parse("7").branchId()).isEqualTo(7L);
        assertThat(StaffService.BranchFilter.parse("abc")).isEqualTo(StaffService.BranchFilter.ALL);
    }
}
