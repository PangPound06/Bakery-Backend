package com.app.my_project.dto.request;

import java.util.List;

/** body ของ POST/PUT /api/supply-items */
public record SupplyItemRequest(String name, String unit, String category) {

    public static final List<String> CATEGORIES = List.of("วัตถุดิบ", "บรรจุภัณฑ์", "อุปกรณ์");
    private static final int MAX_NAME = 120;
    private static final int MAX_UNIT = 20;

    /** ตัดช่องว่างหัวท้าย / ช่องว่างซ้อนในชื่อ (กัน "แป้ง  สาลี" กับ "แป้ง สาลี" เป็นคนละรายการ) */
    public SupplyItemRequest normalized() {
        return new SupplyItemRequest(clean(name), clean(unit), clean(category));
    }

    public boolean isValid() {
        return name != null && !name.isEmpty() && name.length() <= MAX_NAME
                && unit != null && !unit.isEmpty() && unit.length() <= MAX_UNIT
                && CATEGORIES.contains(category);
    }

    private static String clean(String s) {
        return s == null ? null : s.trim().replaceAll("\\s+", " ");
    }
}
