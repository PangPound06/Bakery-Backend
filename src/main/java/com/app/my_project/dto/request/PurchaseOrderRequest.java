package com.app.my_project.dto.request;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * body ของ POST /api/purchase-orders (มี supplierId) และ PUT /api/purchase-orders/{id}/lines (ไม่ใช้ supplierId)
 * ชื่อ Supplier / ชื่อรายการ / ยอดรวม server หาเองทั้งหมด
 */
public record PurchaseOrderRequest(Long supplierId, String note, List<Line> lines) {

    public record Line(Long supplyItemId, Double qty, Double unitPrice) {

        boolean isValid() {
            return supplyItemId != null
                    && qty != null && Double.isFinite(qty) && qty > 0
                    && unitPrice != null && Double.isFinite(unitPrice) && unitPrice >= 0;
        }
    }

    private static final int MAX_LINES = 50;
    private static final int MAX_NOTE = 500;

    /** อย่างน้อย 1 รายการ ไม่เกิน MAX_LINES ทุกบรรทัดถูกต้อง และไม่เลือกรายการเดียวกันซ้ำ */
    public boolean hasValidLines() {
        if (lines == null || lines.isEmpty() || lines.size() > MAX_LINES) return false;
        if (!lines.stream().allMatch(l -> l != null && l.isValid())) return false;
        return new HashSet<>(lines.stream().map(Line::supplyItemId).toList()).size() == lines.size();
    }

    public List<Long> supplyItemIds() {
        return lines.stream().map(Line::supplyItemId).filter(Objects::nonNull).toList();
    }

    public String cleanNote() {
        if (note == null || note.isBlank()) return null;
        String trimmed = note.trim();
        return trimmed.length() > MAX_NOTE ? trimmed.substring(0, MAX_NOTE) : trimmed;
    }
}
