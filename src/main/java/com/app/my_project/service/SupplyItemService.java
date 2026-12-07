package com.app.my_project.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import com.app.my_project.dto.request.SupplyItemRequest;
import com.app.my_project.entity.SupplyItemEntity;
import com.app.my_project.repository.SupplyItemRepository;

/** รายการของที่ร้านซื้อ — BUSINESS_RULES.md ข้อ 12 */
@Service
public class SupplyItemService {

    public enum Outcome { OK, NOT_FOUND, INVALID, DUPLICATE }

    public record Result(Outcome outcome, SupplyItemEntity item) {
        public static Result ok(SupplyItemEntity item) { return new Result(Outcome.OK, item); }
        public static Result of(Outcome outcome) { return new Result(outcome, null); }
    }

    private final SupplyItemRepository items;

    public SupplyItemService(SupplyItemRepository items) {
        this.items = items;
    }

    @Transactional(readOnly = true)
    public List<SupplyItemEntity> list() {
        return items.findAllByOrderByNameAsc();
    }

    @Transactional
    public Result create(SupplyItemRequest request) {
        SupplyItemRequest req = request.normalized();
        if (!req.isValid()) return Result.of(Outcome.INVALID);
        if (items.existsByNameIgnoreCaseAndUnit(req.name(), req.unit())) return Result.of(Outcome.DUPLICATE);
        return Result.ok(items.save(apply(new SupplyItemEntity(), req)));
    }

    /** แก้ชื่อ/หน่วยไม่กระทบ PO เก่า (PO เก็บชื่อ ณ วันที่สั่งไว้แล้ว) */
    @Transactional
    public Result update(Long id, SupplyItemRequest request) {
        SupplyItemRequest req = request.normalized();
        if (!req.isValid()) return Result.of(Outcome.INVALID);
        Optional<SupplyItemEntity> found = items.findById(id);
        if (found.isEmpty()) return Result.of(Outcome.NOT_FOUND);
        if (items.existsByNameIgnoreCaseAndUnitAndIdNot(req.name(), req.unit(), id)) return Result.of(Outcome.DUPLICATE);
        return Result.ok(items.save(apply(found.get(), req)));
    }

    @Transactional
    public Result toggleActive(Long id) {
        return items.findById(id)
                .map(item -> {
                    item.setActive(!item.isActive());
                    return Result.ok(items.save(item));
                })
                .orElseGet(() -> Result.of(Outcome.NOT_FOUND));
    }

    private static SupplyItemEntity apply(SupplyItemEntity item, SupplyItemRequest req) {
        item.setName(req.name());
        item.setUnit(req.unit());
        item.setCategory(req.category());
        return item;
    }
}
