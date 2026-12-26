package com.app.my_project.service;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.common.Fulfillment;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.common.StaffRole;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.OrderRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;

/**
 * สาขาของคำสั่งซื้อ: ใครเห็นของสาขาไหน และการย้ายสาขา (BUSINESS_RULES.md ข้อ 15)
 *
 * - Owner และพนักงานที่ยังไม่ระบุสาขา เห็นทุกสาขา
 * - พนักงานที่ประจำสาขา เห็นและจัดการได้เฉพาะสาขาตัวเอง + คำสั่งซื้อที่ไม่ระบุสาขา
 */
@Service
public class OrderBranchService {

    /** ย้ายได้ก่อนออกส่งเท่านั้น */
    static final Set<String> MOVABLE_STATUSES = Set.of("pending", "confirmed", "preparing");

    public enum MoveOutcome { OK, NOT_FOUND, NOT_DELIVERY, LOCKED, BRANCH_UNAVAILABLE }

    private final CurrentUser currentUser;
    private final OrderRepository orders;
    private final StoreBranchService branches;

    public OrderBranchService(CurrentUser currentUser, OrderRepository orders, StoreBranchService branches) {
        this.currentUser = currentUser;
        this.orders = orders;
        this.branches = branches;
    }

    /**
     * ขอบเขตที่คนเรียกเห็นได้ ร่วมกับตัวกรองที่เลือกบนหน้าจอ — ว่าง = ไม่ใช่แอดมิน
     * พนักงานประจำสาขาขอดูสาขาอื่นไม่ได้ ได้ขอบเขตของตัวเองกลับไปแทน
     */
    public Optional<OrderBranchFilter> filterFor(String auth, String requested) {
        return currentUser.admin(auth).map(admin -> {
            OrderBranchFilter wanted = OrderBranchFilter.parse(requested);
            return assignedBranch(admin)
                    .map(own -> wanted.equals(OrderBranchFilter.only(own)) || wanted.equals(OrderBranchFilter.UNASSIGNED)
                            ? wanted
                            : OrderBranchFilter.staffOf(own))
                    .orElse(wanted);
        });
    }

    /** สาขาที่คนเรียกถูกจำกัดให้เห็น — ว่าง = เห็นทุกสาขา (หรือไม่ใช่แอดมิน) */
    public Optional<Long> restrictedTo(String auth) {
        return currentUser.admin(auth).flatMap(OrderBranchService::assignedBranch);
    }

    /** พนักงานคนนี้ห้ามแตะ order นี้เพราะเป็นของสาขาอื่น (ลูกค้าและ order ที่ไม่มีอยู่ = false ให้ด่านอื่นตัดสิน) */
    public boolean isOtherBranch(String auth, Long orderId) {
        return restrictedTo(auth)
                .filter(own -> orders.findById(orderId).filter(o -> isOtherBranch(own, o)).isPresent())
                .isPresent();
    }

    public boolean isOtherBranch(String auth, OrderEntity order) {
        return restrictedTo(auth).filter(own -> isOtherBranch(own, order)).isPresent();
    }

    /** order ที่พนักงานสร้างเอง (POS) เป็นของสาขาที่พนักงานประจำ */
    public void assignCreatorBranch(String auth, Long orderId) {
        currentUser.admin(auth).map(AdminEntity::getBranchId)
                .ifPresent(branchId -> orders.assignBranch(orderId, branchId));
    }

    /**
     * ย้าย order จัดส่งไปให้สาขาอื่นทำ (ของหมด/งานล้น) — เฉพาะที่จ่ายแล้วและยังไม่ออกส่ง
     * มารับที่ร้านย้ายไม่ได้ เพราะลูกค้าเป็นคนเลือกสาขาเอง · ราคา เลขคำสั่งซื้อ และการจ่ายเงินไม่เปลี่ยน
     */
    public MoveOutcome move(Long orderId, Long branchId) {
        Optional<OrderEntity> order = orders.findById(orderId);
        if (order.isEmpty())
            return MoveOutcome.NOT_FOUND;
        if (!Fulfillment.isHomeDelivery(order.get().getOrderType(), order.get().getFulfillment()))
            return MoveOutcome.NOT_DELIVERY;
        if (branchId == null || branches.findById(branchId).filter(StoreBranchEntity::isActive).isEmpty())
            return MoveOutcome.BRANCH_UNAVAILABLE;
        return orders.moveBranch(orderId, branchId, PaymentStateService.PAID, MOVABLE_STATUSES) > 0
                ? MoveOutcome.OK
                : MoveOutcome.LOCKED;
    }

    private static boolean isOtherBranch(Long own, OrderEntity order) {
        return !OrderBranchFilter.staffOf(own).matches(order.getBranchId());
    }

    private static Optional<Long> assignedBranch(AdminEntity admin) {
        return StaffRole.isOwner(admin.getRole()) ? Optional.empty() : Optional.ofNullable(admin.getBranchId());
    }
}
