package com.app.my_project.dto.response;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import com.app.my_project.common.Money;
import com.app.my_project.common.PoStatus;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;

/**
 * รายงานการซื้อในช่วงวันที่สั่ง — นับเฉพาะ PO ที่ได้รับของแล้ว (ของเข้าร้านจริง)
 * ใช้ตอบว่า "ซื้ออะไร เท่าไหร่ จากใคร ราคาเปลี่ยนไปไหม"
 *
 * @param receivedTotal ยอดซื้อที่รับของแล้ว
 * @param onOrderTotal  ยอดที่สั่งไว้แต่ยังไม่ได้รับ (รอ/ยืนยันแล้ว)
 */
public record PurchaseReport(
        LocalDate from,
        LocalDate to,
        double receivedTotal,
        int receivedPoCount,
        double onOrderTotal,
        List<SupplierSpend> bySupplier,
        List<ItemSpend> byItem,
        List<MonthSpend> byMonth) {

    public record SupplierSpend(Long supplierId, String supplierName, double total, int poCount) {}

    /** avgPrice = ยอดรวม ÷ จำนวนรวม · lastPrice = ราคาในใบล่าสุด */
    public record ItemSpend(Long supplyItemId, String name, String unit, String category,
                            double qty, double total, double avgPrice,
                            double lastPrice, String lastSupplier, LocalDate lastOrderedOn) {}

    /** month = "2026-12" — มีทุกเดือนในช่วง (เดือนที่ไม่ได้ซื้อเป็น 0) */
    public record MonthSpend(String month, double total) {}

    public static PurchaseReport of(List<PurchaseOrderEntity> ordered, Map<Long, String> categoryById,
                                    LocalDate from, LocalDate to) {
        List<PurchaseOrderEntity> received = ordered.stream()
                .filter(po -> PoStatus.of(po.getStatus()) == PoStatus.DELIVERED)
                .sorted(Comparator.comparing(PurchaseOrderEntity::getCreatedAt))
                .toList();
        double onOrder = ordered.stream()
                .filter(po -> !PoStatus.of(po.getStatus()).isFinal())
                .mapToDouble(PurchaseReport::totalOf)
                .sum();

        return new PurchaseReport(from, to,
                Money.baht(received.stream().mapToDouble(PurchaseReport::totalOf).sum()),
                received.size(),
                Money.baht(onOrder),
                bySupplier(received),
                byItem(received, categoryById),
                byMonth(received, from, to));
    }

    private static List<SupplierSpend> bySupplier(List<PurchaseOrderEntity> received) {
        Map<Long, List<PurchaseOrderEntity>> grouped = new LinkedHashMap<>();
        received.forEach(po -> grouped.computeIfAbsent(po.getSupplierId(), k -> new ArrayList<>()).add(po));
        return grouped.entrySet().stream()
                .map(e -> {
                    List<PurchaseOrderEntity> pos = e.getValue();
                    String latestName = pos.get(pos.size() - 1).getSupplierName();
                    double total = pos.stream().mapToDouble(PurchaseReport::totalOf).sum();
                    return new SupplierSpend(e.getKey(), latestName, Money.baht(total), pos.size());
                })
                .sorted(Comparator.comparingDouble(SupplierSpend::total).reversed())
                .toList();
    }

    private static List<ItemSpend> byItem(List<PurchaseOrderEntity> received, Map<Long, String> categoryById) {
        // received เรียงตามวันที่สั่งแล้ว → แถวสุดท้ายของแต่ละรายการคือใบล่าสุด
        Map<Long, ItemAcc> acc = new LinkedHashMap<>();
        for (PurchaseOrderEntity po : received) {
            for (PurchaseOrderLineEntity line : po.getLines()) {
                acc.computeIfAbsent(line.getSupplyItemId(), k -> new ItemAcc()).add(po, line);
            }
        }
        return acc.entrySet().stream()
                .map(e -> e.getValue().toSpend(e.getKey(), categoryById.get(e.getKey())))
                .sorted(Comparator.comparingDouble(ItemSpend::total).reversed())
                .toList();
    }

    private static List<MonthSpend> byMonth(List<PurchaseOrderEntity> received, LocalDate from, LocalDate to) {
        Map<YearMonth, Double> totals = new TreeMap<>();
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            totals.put(m, 0.0);
        }
        received.forEach(po -> totals.merge(YearMonth.from(po.getCreatedAt()), totalOf(po), Double::sum));
        return totals.entrySet().stream()
                .map(e -> new MonthSpend(e.getKey().toString(), Money.baht(e.getValue())))
                .toList();
    }

    private static double totalOf(PurchaseOrderEntity po) {
        return po.getTotal() == null ? 0 : po.getTotal();
    }

    /** ตัวสะสมยอดของรายการเดียว */
    private static final class ItemAcc {
        private double qty;
        private double total;
        private PurchaseOrderEntity lastPo;
        private PurchaseOrderLineEntity lastLine;

        void add(PurchaseOrderEntity po, PurchaseOrderLineEntity line) {
            qty += line.getQty();
            total += line.getLineTotal();
            lastPo = po;
            lastLine = line;
        }

        ItemSpend toSpend(Long supplyItemId, String category) {
            double avg = qty > 0 ? total / qty : 0;
            return new ItemSpend(supplyItemId, lastLine.getItemName(), lastLine.getUnit(), category,
                    Money.qty(qty), Money.baht(total), Money.baht(avg),
                    lastLine.getUnitPrice(), lastPo.getSupplierName(), lastPo.getCreatedAt().toLocalDate());
        }
    }
}
