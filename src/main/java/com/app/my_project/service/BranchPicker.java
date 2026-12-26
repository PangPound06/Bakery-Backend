package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.Shortage;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * เลือกสาขาที่จะทำ order ออนไลน์ (BUSINESS_RULES.md ข้อ 16)
 *
 * มารับที่ร้าน = สาขาที่ลูกค้าเลือก และต้องมีของครบ
 * จัดส่ง = สาขาที่ใกล้หมุดที่สุดซึ่งมีของครบทั้งตะกร้า — order หนึ่งใบออกจากสาขาเดียวเสมอ
 */
@Service
public class BranchPicker {

    private final StoreBranchService branches;
    private final StockService stock;

    public BranchPicker(StoreBranchService branches, StockService stock) {
        this.branches = branches;
        this.stock = stock;
    }

    /**
     * @param pickupBranchId สาขาที่มารับ — null = จัดส่ง
     * @return id สาขา หรือ null ถ้าร้านยังไม่มีสาขาที่ส่งได้เลย
     * @throws PricingService.CartValidationException ไม่มีสาขาไหนมีของครบ (ข้อความบอกว่าอะไรขาด)
     */
    public Long pick(Long pickupBranchId, GeoPoint destination, List<Need> needs) {
        if (pickupBranchId != null) {
            List<Shortage> missing = stock.shortages(pickupBranchId, needs);
            if (!missing.isEmpty())
                throw new PricingService.CartValidationException(
                        "สาขาที่เลือกมีของไม่พอ: " + text(missing) + " — เลือกสาขาอื่นหรือลดจำนวน");
            return pickupBranchId;
        }

        StoreBranchEntity closest = null;
        List<Shortage> closestMissing = List.of();
        for (StoreBranchEntity branch : branches.activeByDistance(destination)) {
            List<Shortage> missing = stock.shortages(branch.getId(), needs);
            if (missing.isEmpty())
                return branch.getId();
            // บอกลูกค้าจากสาขาที่ขาดน้อยที่สุด (เท่ากัน = ใกล้กว่า) จะได้แก้ตะกร้าน้อยที่สุด
            if (closest == null || missing.size() < closestMissing.size()) {
                closest = branch;
                closestMissing = missing;
            }
        }
        if (closest == null)
            return null;
        throw new PricingService.CartValidationException("ไม่มีสาขาไหนมีของครบทั้งตะกร้า — " + closest.getName()
                + " ขาด: " + text(closestMissing) + " กรุณาลดจำนวนหรือแยกสั่ง");
    }

    /** ของในตะกร้าเป็น "ชิ้น" */
    public static List<Need> needsOf(PricingService.PricedCart cart) {
        return cart.lines().stream().map(l -> new Need(l.productId(), l.productName(), l.rawQuantity())).toList();
    }

    public static String text(List<Shortage> missing) {
        return missing.stream().map(Shortage::toString).collect(Collectors.joining(", "));
    }
}
