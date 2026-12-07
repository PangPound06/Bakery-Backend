package com.app.my_project.service;

import com.app.my_project.common.PaymentTerms;
import com.app.my_project.common.PoPayment;
import com.app.my_project.common.PoStatus;
import com.app.my_project.dto.request.PurchaseOrderRequest;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;
import com.app.my_project.entity.SupplierEntity;
import com.app.my_project.entity.SupplyItemEntity;
import com.app.my_project.repository.PurchaseOrderRepository;
import com.app.my_project.repository.SupplierRepository;
import com.app.my_project.repository.SupplyItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * ใบสั่งซื้อถึง Supplier — BUSINESS_RULES.md ข้อ 12
 *
 * - รายการเลือกจาก tb_supply_items เท่านั้น ราคารวมคิดที่ server
 * - รับของแล้ว (delivered) / ปฏิเสธแล้ว (rejected) แก้รายการหรือเปลี่ยนสถานะไม่ได้
 * - รับของ → บันทึกวันที่รับ + วันครบกำหนด = วันที่รับ + เครดิตของ Supplier
 * - ปฏิเสธ → ไม่ต้องจ่าย (cancelled) · จ่ายแล้วปฏิเสธไม่ได้
 */
@Service
public class PurchaseOrderService {

    public enum Outcome { OK, NOT_FOUND, INVALID, SUPPLIER_UNAVAILABLE, ITEM_UNAVAILABLE, LOCKED, ALREADY_PAID }

    public record Result(Outcome outcome, PurchaseOrderEntity po) {
        public static Result ok(PurchaseOrderEntity po) { return new Result(Outcome.OK, po); }
        public static Result of(Outcome outcome) { return new Result(outcome, null); }
    }

    private final PurchaseOrderRepository orders;
    private final SupplierRepository suppliers;
    private final SupplyItemRepository items;
    private final Clock clock;

    public PurchaseOrderService(PurchaseOrderRepository orders, SupplierRepository suppliers,
                                SupplyItemRepository items, Clock clock) {
        this.orders = orders;
        this.suppliers = suppliers;
        this.items = items;
        this.clock = clock;
    }

    // ── อ่าน ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<PurchaseOrderEntity> list(Long supplierId) {
        return supplierId == null
                ? orders.findAllByOrderByCreatedAtDesc()
                : orders.findBySupplierIdOrderByCreatedAtDesc(supplierId);
    }

    /** PO ที่สั่งในช่วงวันที่ (รวมวันสุดท้าย) — ใช้กับรายงานและ export */
    @Transactional(readOnly = true)
    public List<PurchaseOrderEntity> orderedBetween(LocalDate from, LocalDate to) {
        return orders.findByCreatedAtBetweenOrderByCreatedAtAsc(from.atStartOfDay(), to.plusDays(1).atStartOfDay().minusNanos(1));
    }

    /** ประเภทของแต่ละรายการ (ใช้ในรายงาน) */
    @Transactional(readOnly = true)
    public Map<Long, String> categoriesById() {
        return items.findAll().stream().collect(Collectors.toMap(SupplyItemEntity::getId, SupplyItemEntity::getCategory));
    }

    // ── สร้าง / แก้รายการ ─────────────────────────────────────────

    @Transactional
    public Result create(PurchaseOrderRequest req) {
        Optional<SupplierEntity> supplier = Optional.ofNullable(req.supplierId())
                .flatMap(suppliers::findById)
                .filter(s -> "active".equals(s.getStatus()));
        if (supplier.isEmpty()) return Result.of(Outcome.SUPPLIER_UNAVAILABLE);

        return toLines(req, List.of()).map(lines -> {
            PurchaseOrderEntity po = new PurchaseOrderEntity();
            po.setSupplierId(supplier.get().getId());
            po.setSupplierName(supplier.get().getName());
            po.setPoCode(nextPoCode());
            po.setNote(req.cleanNote());
            po.replaceLines(lines);
            return Result.ok(orders.save(po));
        }, Result::of);
    }

    /** แก้รายการ + หมายเหตุ ได้เฉพาะ PO ที่ยังไม่จบ */
    @Transactional
    public Result replaceLines(Long id, PurchaseOrderRequest req) {
        Optional<PurchaseOrderEntity> found = orders.findWithLinesById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);
        PurchaseOrderEntity po = found.get();
        if (PoStatus.of(po.getStatus()).isFinal()) return Result.of(Outcome.LOCKED);

        // รายการที่อยู่ในใบนี้แล้ว ถูกปิดใช้ทีหลังก็ยังคงไว้ได้
        List<Long> alreadyOnPo = po.getLines().stream().map(PurchaseOrderLineEntity::getSupplyItemId).toList();
        return toLines(req, alreadyOnPo).map(lines -> {
            po.setNote(req.cleanNote());
            po.replaceLines(lines);
            return Result.ok(orders.save(po));
        }, Result::of);
    }

    // ── สถานะ ─────────────────────────────────────────────────────

    @Transactional
    public Result changeStatus(Long id, String status) {
        Optional<PoStatus> next = PoStatus.parse(status);
        if (next.isEmpty()) return Result.of(Outcome.INVALID);
        Optional<PurchaseOrderEntity> found = orders.findWithLinesById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);

        PurchaseOrderEntity po = found.get();
        PoStatus current = PoStatus.of(po.getStatus());
        if (current == next.get()) return Result.ok(po);
        if (current.isFinal()) return Result.of(Outcome.LOCKED);

        switch (next.get()) {
            case DELIVERED -> receive(po);
            case REJECTED -> {
                if (PoPayment.of(po.getPaymentStatus()) == PoPayment.PAID) return Result.of(Outcome.ALREADY_PAID);
                po.setPaymentStatus(PoPayment.CANCELLED.value);
            }
            default -> { }
        }
        po.setStatus(next.get().value);
        return Result.ok(orders.save(po));
    }

    /** จ่าย / ยังไม่จ่าย — "ยกเลิก" ระบบตั้งเองตอนปฏิเสธ PO */
    @Transactional
    public Result changePayment(Long id, String paymentStatus) {
        Optional<PoPayment> next = PoPayment.parse(paymentStatus).filter(p -> p != PoPayment.CANCELLED);
        if (next.isEmpty()) return Result.of(Outcome.INVALID);
        Optional<PurchaseOrderEntity> found = orders.findWithLinesById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);

        PurchaseOrderEntity po = found.get();
        if (PoStatus.of(po.getStatus()) == PoStatus.REJECTED) return Result.of(Outcome.LOCKED);
        if (PoPayment.of(po.getPaymentStatus()) == next.get()) return Result.ok(po);

        po.setPaymentStatus(next.get().value);
        po.setPaidAt(next.get() == PoPayment.PAID ? LocalDateTime.now(clock) : null);
        return Result.ok(orders.save(po));
    }

    // ── ภายใน ─────────────────────────────────────────────────────

    private void receive(PurchaseOrderEntity po) {
        LocalDateTime now = LocalDateTime.now(clock);
        int creditDays = suppliers.findById(po.getSupplierId())
                .map(SupplierEntity::getPaymentTerms)
                .map(PaymentTerms::days)
                .orElse(0);
        po.setReceivedAt(now);
        po.setDueDate(now.toLocalDate().plusDays(creditDays));
    }

    /** แปลงบรรทัดจากหน้าเว็บ → บรรทัดของ PO (ชื่อ/หน่วยจาก tb_supply_items) */
    private Either toLines(PurchaseOrderRequest req, List<Long> allowInactive) {
        if (!req.hasValidLines()) return Either.failed(Outcome.INVALID);
        Map<Long, SupplyItemEntity> byId = items.findAllById(req.supplyItemIds()).stream()
                .collect(Collectors.toMap(SupplyItemEntity::getId, Function.identity()));
        boolean allUsable = req.lines().stream().allMatch(l -> {
            SupplyItemEntity item = byId.get(l.supplyItemId());
            return item != null && (item.isActive() || allowInactive.contains(item.getId()));
        });
        if (!allUsable) return Either.failed(Outcome.ITEM_UNAVAILABLE);
        return Either.ready(req.lines().stream()
                .map(l -> PurchaseOrderLineEntity.of(byId.get(l.supplyItemId()), l.qty(), l.unitPrice()))
                .toList());
    }

    /** PO-ปี-ลำดับในปีนั้น (ข้ามเลขที่มีแล้ว) */
    private String nextPoCode() {
        String prefix = "PO-" + LocalDate.now(clock).getYear() + "-";
        long seq = orders.countByPoCodeStartingWith(prefix) + 1;
        String code = prefix + String.format("%03d", seq);
        while (orders.existsByPoCode(code)) {
            code = prefix + String.format("%03d", ++seq);
        }
        return code;
    }

    /** ผลของ toLines: บรรทัดที่พร้อมบันทึก หรือเหตุที่ใช้ไม่ได้ */
    private record Either(Outcome error, List<PurchaseOrderLineEntity> lines) {
        static Either failed(Outcome outcome) { return new Either(outcome, null); }
        static Either ready(List<PurchaseOrderLineEntity> lines) { return new Either(null, lines); }

        Result map(Function<List<PurchaseOrderLineEntity>, Result> onLines, Function<Outcome, Result> onError) {
            return error == null ? onLines.apply(lines) : onError.apply(error);
        }
    }
}
