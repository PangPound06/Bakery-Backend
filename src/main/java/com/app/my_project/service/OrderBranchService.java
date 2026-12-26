package com.app.my_project.service;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.common.Fulfillment;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.common.StaffRole;
import com.app.my_project.entity.AdminEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.OrderItemRepository;
import com.app.my_project.repository.OrderRepository;
import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.Shortage;
import com.app.my_project.service.StockService.StockChange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * สาขาของคำสั่งซื้อ: ใครเห็นของสาขาไหน และการย้ายสาขา (BUSINESS_RULES.md ข้อ 15)
 *
 * - Owner และพนักงานที่ยังไม่ระบุสาขา เห็นทุกสาขา
 * - พนักงานที่ประจำสาขา เห็นและจัดการได้เฉพาะสาขาตัวเอง + คำสั่งซื้อที่ไม่ระบุสาขา
 * กติกาเดียวกันใช้กับรอบอาหารในครัว การจองโต๊ะ และการแก้สต็อก
 */
@Service
public class OrderBranchService {

    /** ย้ายได้ก่อนออกส่งเท่านั้น */
    static final Set<String> MOVABLE_STATUSES = Set.of("pending", "confirmed", "preparing");

    public enum MoveOutcome { OK, NOT_FOUND, NOT_DELIVERY, LOCKED, BRANCH_UNAVAILABLE, OUT_OF_STOCK }

    /** @param detail ของที่ขาด (เฉพาะ OUT_OF_STOCK) */
    public record MoveResult(MoveOutcome outcome, String detail) {
        static MoveResult of(MoveOutcome outcome) {
            return new MoveResult(outcome, null);
        }
    }

    private final CurrentUser currentUser;
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final StoreBranchService branches;
    private final StockService stock;

    public OrderBranchService(CurrentUser currentUser, OrderRepository orders, OrderItemRepository items,
            StoreBranchService branches, StockService stock) {
        this.currentUser = currentUser;
        this.orders = orders;
        this.items = items;
        this.branches = branches;
        this.stock = stock;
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

    /** เหมือน {@link #isOtherBranch(String, OrderEntity)} สำหรับข้อมูลที่รู้แค่รหัสสาขา (รอบอาหาร / การจอง) */
    public boolean isOtherBranchId(String auth, Long branchId) {
        return restrictedTo(auth).filter(own -> !OrderBranchFilter.staffOf(own).matches(branchId)).isPresent();
    }

    /**
     * สาขาที่ขายหน้าร้าน (POS): พนักงานประจำสาขา = สาขาตัวเองเสมอ · คนอื่นใช้สาขาที่เลือกบนหน้าจอ
     * ไม่ได้เลือก → สาขาประจำของ Owner → สาขาเดียวที่ร้านมี · ว่าง = ต้องให้เลือกก่อน
     */
    public Optional<Long> sellingBranch(String auth, Long requested) {
        Optional<AdminEntity> admin = currentUser.admin(auth);
        Optional<Long> own = admin.flatMap(OrderBranchService::assignedBranch);
        if (own.isPresent())
            return own;
        if (requested != null)
            return Optional.of(requested).filter(branches::isActive);
        return admin.map(AdminEntity::getBranchId).or(() -> {
            List<StoreBranchEntity> active = branches.listActive();
            return active.size() == 1 ? Optional.of(active.get(0).getId()) : Optional.empty();
        });
    }

    /**
     * ย้าย order จัดส่งไปให้สาขาอื่นทำ (ของหมด/งานล้น) — เฉพาะที่จ่ายแล้วและยังไม่ออกส่ง
     * สาขาใหม่ต้องมีของครบ · ของที่จองไว้ย้ายตาม (คืนสาขาเดิม ตัดสาขาใหม่) ใน transaction เดียวกัน
     * มารับที่ร้านย้ายไม่ได้ เพราะลูกค้าเป็นคนเลือกสาขาเอง · ราคา เลขคำสั่งซื้อ และการจ่ายเงินไม่เปลี่ยน
     */
    @Transactional
    public MoveResult move(Long orderId, Long branchId) {
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return MoveResult.of(MoveOutcome.NOT_FOUND);
        OrderEntity order = found.get();
        if (!Fulfillment.isHomeDelivery(order.getOrderType(), order.getFulfillment()))
            return MoveResult.of(MoveOutcome.NOT_DELIVERY);
        if (!branches.isActive(branchId))
            return MoveResult.of(MoveOutcome.BRANCH_UNAVAILABLE);
        Long from = order.getBranchId();
        if (Objects.equals(from, branchId))
            return MoveResult.of(MoveOutcome.OK);

        List<Need> needs = items.findByOrderId(orderId).stream()
                .map(i -> new Need(i.getProductId(), i.getProductName(),
                        i.getQuantity() - Objects.requireNonNullElse(i.getCancelledQty(), 0)))
                .filter(n -> n.quantity() > 0)
                .toList();
        List<Shortage> missing = stock.shortages(branchId, needs);
        if (!missing.isEmpty())
            return new MoveResult(MoveOutcome.OUT_OF_STOCK, BranchPicker.text(missing));

        if (orders.moveBranch(orderId, from == null ? -1L : from, branchId, PaymentStateService.PAID, MOVABLE_STATUSES) == 0)
            return MoveResult.of(MoveOutcome.LOCKED);
        stock.transfer(from, branchId, needs.stream().map(n -> new StockChange(n.productId(), n.quantity())).toList());
        return MoveResult.of(MoveOutcome.OK);
    }

    private static boolean isOtherBranch(Long own, OrderEntity order) {
        return !OrderBranchFilter.staffOf(own).matches(order.getBranchId());
    }

    private static Optional<Long> assignedBranch(AdminEntity admin) {
        return StaffRole.isOwner(admin.getRole()) ? Optional.empty() : Optional.ofNullable(admin.getBranchId());
    }
}
