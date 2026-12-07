package com.app.my_project.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import com.app.my_project.common.PoPayment;
import com.app.my_project.common.PoStatus;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.entity.PurchaseOrderLineEntity;

/**
 * Export PO เป็น CSV — หนึ่งแถวต่อหนึ่งรายการ (เอาไป pivot ใน Excel / Google Sheets ได้ทันที)
 * ขึ้นต้นด้วย BOM ให้ Excel อ่านภาษาไทยถูก
 */
public final class PurchaseOrderCsv {

    public static final String BOM = "﻿";
    private static final String NEWLINE = "\r\n";
    private static final List<String> HEADER = List.of(
            "วันที่สั่ง", "รหัส PO", "Supplier", "รายการ", "ประเภท", "จำนวน", "หน่วย",
            "ราคาต่อหน่วย", "ยอดรายการ", "ยอดรวม PO", "สถานะ PO", "วันที่รับของ",
            "ครบกำหนดชำระ", "สถานะชำระ", "วันที่ชำระ", "หมายเหตุ");

    private PurchaseOrderCsv() {}

    public static String of(List<PurchaseOrderEntity> pos, Map<Long, String> categoryById) {
        Stream<List<String>> rows = pos.stream().flatMap(po -> po.getLines().isEmpty()
                ? Stream.of(row(po, null, null))
                : po.getLines().stream().map(line -> row(po, line, categoryById.get(line.getSupplyItemId()))));
        return BOM + Stream.concat(Stream.of(HEADER), rows)
                .map(cells -> cells.stream().map(PurchaseOrderCsv::cell).collect(Collectors.joining(",")))
                .collect(Collectors.joining(NEWLINE)) + NEWLINE;
    }

    private static List<String> row(PurchaseOrderEntity po, PurchaseOrderLineEntity line, String category) {
        return List.of(
                date(po.getCreatedAt()),
                text(po.getPoCode()),
                text(po.getSupplierName()),
                line == null ? "" : line.getItemName(),
                text(category),
                line == null ? "" : number(line.getQty()),
                line == null ? "" : line.getUnit(),
                line == null ? "" : baht(line.getUnitPrice()),
                line == null ? "" : baht(line.getLineTotal()),
                baht(po.getTotal() == null ? 0 : po.getTotal()),
                PoStatus.of(po.getStatus()).label,
                date(po.getReceivedAt()),
                date(po.getDueDate()),
                PoPayment.of(po.getPaymentStatus()).label,
                date(po.getPaidAt()),
                text(po.getNote()));
    }

    /**
     * ใส่ "" เมื่อมี , " หรือขึ้นบรรทัด · ข้อความที่ขึ้นต้นด้วย = + - @ ใส่ ' นำหน้า
     * กัน Excel ตีความเป็นสูตร (CSV injection) — ตัวเลขที่ระบบสร้างเองไม่ติดลบจึงไม่โดน
     */
    static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            v = "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private static String text(String s) {
        return s == null ? "" : s;
    }

    private static String date(LocalDateTime t) {
        return t == null ? "" : t.toLocalDate().toString();
    }

    private static String date(LocalDate d) {
        return d == null ? "" : d.toString();
    }

    private static String baht(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    /** 2.5 → "2.5" · 10.0 → "10" */
    private static String number(double v) {
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }
}
