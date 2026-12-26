package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.Shortage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * เลือกสาขาที่จะทำ order ออนไลน์ (BUSINESS_RULES.md ข้อ 16)
 *
 * มารับที่ร้าน = สาขาที่ลูกค้าเลือก และต้องมีของครบ
 * จัดส่ง = สาขาที่ใกล้หมุดที่สุดในระยะจัดส่งซึ่งมีของครบทั้งตะกร้า — order หนึ่งใบออกจากสาขาเดียวเสมอ
 */
@Service
public class BranchPicker {

    /** NO_BRANCH = ร้านยังไม่มีสาขาที่เปิดอยู่และตั้งพิกัดไว้ (ไม่กั้นการสั่ง) */
    public enum QuoteStatus { OK, OUT_OF_RANGE, OUT_OF_STOCK, NO_BRANCH }

    /**
     * @param branch  OK = สาขาที่จะส่ง · OUT_OF_RANGE = สาขาที่ใกล้ที่สุด · OUT_OF_STOCK = สาขาที่ขาดน้อยที่สุด
     * @param km      ระยะเส้นตรงจากสาขานั้น (null = ไม่มีหมุด)
     * @param missing ของที่ขาด (เฉพาะ OUT_OF_STOCK)
     */
    public record DeliveryQuote(QuoteStatus status, StoreBranchEntity branch, Double km, String missing) {
    }

    private final StoreBranchService branches;
    private final StockService stock;

    /** ระยะจัดส่งไกลสุดจากสาขา (กม. เส้นตรง) */
    private final int maxKm;

    public BranchPicker(StoreBranchService branches, StockService stock,
            @Value("${delivery.max-km:35}") int maxKm) {
        this.branches = branches;
        this.stock = stock;
        this.maxKm = maxKm;
    }

    /**
     * @param pickupBranchId สาขาที่มารับ — null = จัดส่ง
     * @return id สาขา หรือ null ถ้าร้านยังไม่มีสาขาที่ส่งได้เลย
     * @throws PricingService.CartValidationException นอกระยะจัดส่ง หรือไม่มีสาขาไหนมีของครบ (ข้อความบอกเหตุผล)
     */
    public Long pick(Long pickupBranchId, GeoPoint destination, List<Need> needs) {
        if (pickupBranchId != null) {
            List<Shortage> missing = stock.shortages(pickupBranchId, needs);
            if (!missing.isEmpty())
                throw new PricingService.CartValidationException(
                        "สาขาที่เลือกมีของไม่พอ: " + text(missing) + " — เลือกสาขาอื่นหรือลดจำนวน");
            return pickupBranchId;
        }

        DeliveryQuote quote = quote(destination, needs);
        return switch (quote.status()) {
            case OK -> quote.branch().getId();
            case NO_BRANCH -> null;
            case OUT_OF_RANGE -> throw new PricingService.CartValidationException(String.format(
                    "ที่อยู่นี้อยู่นอกระยะจัดส่ง — ส่งได้ไม่เกิน %d กม. แต่%sอยู่ห่าง %.1f กม. เลือกมารับที่ร้านแทนได้",
                    maxKm, quote.branch().getName(), quote.km()));
            case OUT_OF_STOCK -> throw new PricingService.CartValidationException(
                    "ไม่มีสาขาในระยะจัดส่งที่มีของครบทั้งตะกร้า — " + quote.branch().getName()
                            + " ขาด: " + quote.missing() + " กรุณาลดจำนวนหรือแยกสั่ง");
        };
    }

    /** หมุดนี้ส่งจากสาขาไหน — หน้าชำระเงินใช้บอกลูกค้าก่อนจ่าย และ pick ใช้ตัดสินตอนเริ่มจ่าย */
    public DeliveryQuote quote(GeoPoint destination, List<Need> needs) {
        List<StoreBranchEntity> byDistance = branches.activeByDistance(destination);
        if (byDistance.isEmpty())
            return new DeliveryQuote(QuoteStatus.NO_BRANCH, null, null, null);

        StoreBranchEntity closest = null;
        List<Shortage> closestMissing = List.of();
        for (StoreBranchEntity branch : byDistance) {
            Double km = kmBetween(destination, branch);
            if (km != null && km > maxKm)
                break; // เรียงจากใกล้ไปไกล — ที่เหลือไกลกว่านี้ทั้งหมด
            List<Shortage> missing = stock.shortages(branch.getId(), needs);
            if (missing.isEmpty())
                return new DeliveryQuote(QuoteStatus.OK, branch, km, null);
            // บอกลูกค้าจากสาขาที่ขาดน้อยที่สุด (เท่ากัน = ใกล้กว่า) จะได้แก้ตะกร้าน้อยที่สุด
            if (closest == null || missing.size() < closestMissing.size()) {
                closest = branch;
                closestMissing = missing;
            }
        }
        if (closest == null) {
            StoreBranchEntity nearest = byDistance.get(0);
            return new DeliveryQuote(QuoteStatus.OUT_OF_RANGE, nearest, kmBetween(destination, nearest), null);
        }
        return new DeliveryQuote(QuoteStatus.OUT_OF_STOCK, closest, kmBetween(destination, closest), text(closestMissing));
    }

    public int maxKm() {
        return maxKm;
    }

    /** ระยะเส้นตรง (กม.) — null = order ไม่มีหมุด */
    private static Double kmBetween(GeoPoint destination, StoreBranchEntity branch) {
        return destination == null ? null
                : destination.distanceTo(new GeoPoint(branch.getLatitude(), branch.getLongitude())) / 1000;
    }

    /** ของในตะกร้าเป็น "ชิ้น" */
    public static List<Need> needsOf(PricingService.PricedCart cart) {
        return cart.lines().stream().map(l -> new Need(l.productId(), l.productName(), l.rawQuantity())).toList();
    }

    public static String text(List<Shortage> missing) {
        return missing.stream().map(Shortage::toString).collect(Collectors.joining(", "));
    }
}
