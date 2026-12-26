package com.app.my_project.service;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.OrderItemEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.OrderItemRepository;
import com.app.my_project.repository.OrderRepository;
import com.app.my_project.service.OrderBranchService.MoveOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Owner เห็นทุกสาขา · พนักงานประจำสาขาเห็นเฉพาะของตัวเอง · ย้ายสาขาได้เฉพาะ order จัดส่งที่ยังไม่ออกส่ง */
@ExtendWith(MockitoExtension.class)
class OrderBranchServiceTest {

    private static final String AUTH = "Bearer staff";

    @Mock private CurrentUser currentUser;
    @Mock private OrderRepository orders;
    @Mock private OrderItemRepository items;
    @Mock private StoreBranchService branches;
    @Mock private StockService stock;

    @InjectMocks private OrderBranchService service;

    private void loginAs(String role, Long branchId) {
        AdminEntity admin = new AdminEntity();
        admin.setRole(role);
        admin.setBranchId(branchId);
        when(currentUser.admin(AUTH)).thenReturn(Optional.of(admin));
    }

    private OrderEntity order(String type, String fulfillment, Long branchId) {
        OrderEntity o = new OrderEntity();
        o.setId(7L);
        o.setOrderType(type);
        o.setFulfillment(fulfillment);
        o.setBranchId(branchId);
        lenient().when(orders.findById(7L)).thenReturn(Optional.of(o));
        return o;
    }

    private static StoreBranchEntity branch(long id) {
        StoreBranchEntity b = new StoreBranchEntity();
        b.setId(id);
        return b;
    }

    @Test
    @DisplayName("Owner (แม้มีสาขาประจำ) และพนักงานที่ยังไม่ระบุสาขา → เลือกดูได้ทุกสาขา")
    void unrestricted() {
        for (Object[] who : new Object[][] { { "owner", 3L }, { "cashier", null } }) {
            loginAs((String) who[0], (Long) who[1]);
            assertThat(service.filterFor(AUTH, null)).contains(OrderBranchFilter.ALL);
            assertThat(service.filterFor(AUTH, "9")).contains(OrderBranchFilter.only(9L));
            assertThat(service.isOtherBranch(AUTH, order("online", "delivery", 9L))).isFalse();
        }
    }

    @Test
    @DisplayName("พนักงานประจำสาขา: ขอดูสาขาอื่นหรือทุกสาขา → ได้แค่สาขาตัวเอง + ที่ไม่ระบุสาขา")
    void restricted_filter() {
        loginAs("admin", 3L);
        assertThat(service.filterFor(AUTH, "9")).contains(OrderBranchFilter.staffOf(3L));
        assertThat(service.filterFor(AUTH, "all")).contains(OrderBranchFilter.staffOf(3L));
        assertThat(service.filterFor(AUTH, "3")).contains(OrderBranchFilter.only(3L));
        assertThat(service.filterFor(AUTH, "none")).contains(OrderBranchFilter.UNASSIGNED);
    }

    @Test
    @DisplayName("พนักงานประจำสาขา: order สาขาอื่นห้ามแตะ · ของตัวเองและที่ไม่ระบุสาขาทำได้")
    void restricted_access() {
        loginAs("rider", 3L);
        order("online", "delivery", 9L);
        assertThat(service.isOtherBranch(AUTH, 7L)).isTrue();
        order("online", "delivery", 3L);
        assertThat(service.isOtherBranch(AUTH, 7L)).isFalse();
        order("dine-in", null, null);
        assertThat(service.isOtherBranch(AUTH, 7L)).isFalse();
    }

    @Test
    @DisplayName("ไม่ใช่แอดมิน → ไม่มีขอบเขต และไม่ถูกมองว่าเป็นสาขาอื่น (ลูกค้าดู order ตัวเองได้)")
    void customer() {
        when(currentUser.admin(AUTH)).thenReturn(Optional.empty());
        assertThat(service.filterFor(AUTH, null)).isEmpty();
        assertThat(service.isOtherBranch(AUTH, order("online", "delivery", 9L))).isFalse();
    }

    @Test
    @DisplayName("POS: พนักงานประจำสาขาขายได้แค่สาขาตัวเอง · Owner ใช้สาขาที่เลือก · ไม่เลือกและมีหลายสาขา → ต้องเลือก")
    void sellingBranch() {
        loginAs("cashier", 3L);
        assertThat(service.sellingBranch(AUTH, 9L)).contains(3L);

        loginAs("owner", null);
        when(branches.isActive(9L)).thenReturn(true);
        assertThat(service.sellingBranch(AUTH, 9L)).contains(9L);
        assertThat(service.sellingBranch(AUTH, 10L)).isEmpty(); // สาขาปิด/ไม่มี

        when(branches.listActive()).thenReturn(List.of(branch(1L), branch(2L)));
        assertThat(service.sellingBranch(AUTH, null)).isEmpty();
        when(branches.listActive()).thenReturn(List.of(branch(1L)));
        assertThat(service.sellingBranch(AUTH, null)).contains(1L);
    }

    private OrderItemEntity item(long productId, int quantity, Integer cancelled) {
        OrderItemEntity i = new OrderItemEntity();
        i.setProductId(productId);
        i.setProductName("สินค้า " + productId);
        i.setQuantity(quantity);
        i.setCancelledQty(cancelled);
        return i;
    }

    @Test
    @DisplayName("ย้ายสาขา: แก้เฉพาะคอลัมน์สาขา ไม่เซฟทั้ง order และย้ายสต็อกเฉพาะของที่ยังไม่ยกเลิก")
    void move_ok() {
        order("online", "delivery", 3L);
        when(branches.isActive(9L)).thenReturn(true);
        when(items.findByOrderId(7L)).thenReturn(List.of(item(1, 8, 0), item(2, 3, 1), item(5, 2, 2)));
        when(stock.shortages(eq(9L), any())).thenReturn(List.of());
        when(orders.moveBranch(7L, 3L, 9L, "paid", OrderBranchService.MOVABLE_STATUSES)).thenReturn(1);

        assertThat(service.move(7L, 9L).outcome()).isEqualTo(MoveOutcome.OK);
        verify(orders, never()).save(any());
        verify(stock).transfer(3L, 9L, List.of(new StockService.StockChange(1L, 8), new StockService.StockChange(2L, 2)));
    }

    @Test
    @DisplayName("ย้ายไม่ได้: ของไม่พอ · ออกส่ง/ยังไม่จ่าย · มารับที่ร้าน · สาขาปิด · ไม่มี order — สต็อกไม่ขยับ")
    void move_rejected() {
        order("online", "delivery", 3L);
        when(branches.isActive(9L)).thenReturn(true);
        when(stock.shortages(eq(9L), any())).thenReturn(List.of(new StockService.Shortage("เค้ก", 8, 2)));
        OrderBranchService.MoveResult r = service.move(7L, 9L);
        assertThat(r.outcome()).isEqualTo(MoveOutcome.OUT_OF_STOCK);
        assertThat(r.detail()).contains("เค้ก");

        when(stock.shortages(eq(9L), any())).thenReturn(List.of());
        assertThat(service.move(7L, 9L).outcome()).isEqualTo(MoveOutcome.LOCKED);
        assertThat(service.move(7L, 10L).outcome()).isEqualTo(MoveOutcome.BRANCH_UNAVAILABLE);

        order("online", "pickup", 3L);
        assertThat(service.move(7L, 9L).outcome()).isEqualTo(MoveOutcome.NOT_DELIVERY);
        assertThat(service.move(404L, 9L).outcome()).isEqualTo(MoveOutcome.NOT_FOUND);
        verify(stock, never()).transfer(any(), any(), any());
    }
}
