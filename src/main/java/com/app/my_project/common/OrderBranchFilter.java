package com.app.my_project.common;

import java.util.List;
import java.util.Objects;

/**
 * ขอบเขตสาขาของคำสั่งซื้อที่จะดึงมาแสดง (BUSINESS_RULES.md ข้อ 15)
 *
 * @param branchId   null = ไม่จำกัดสาขาใดสาขาหนึ่ง
 * @param unassigned รวมคำสั่งซื้อที่ไม่ระบุสาขา (เช่น บิลทานที่ร้าน) ด้วย
 */
public record OrderBranchFilter(Long branchId, boolean unassigned) {

    /** ทุกสาขา รวมที่ไม่ระบุสาขา */
    public static final OrderBranchFilter ALL = new OrderBranchFilter(null, false);
    /** เฉพาะที่ไม่ระบุสาขา */
    public static final OrderBranchFilter UNASSIGNED = new OrderBranchFilter(null, true);

    /** สาขาเดียว */
    public static OrderBranchFilter only(Long branchId) {
        return new OrderBranchFilter(Objects.requireNonNull(branchId), false);
    }

    /** ที่พนักงานประจำสาขาเห็น: สาขาตัวเอง + ที่ไม่ระบุสาขา */
    public static OrderBranchFilter staffOf(Long branchId) {
        return new OrderBranchFilter(Objects.requireNonNull(branchId), true);
    }

    /** "all"/ว่าง = ทุกสาขา · "none" = ไม่ระบุสาขา · ตัวเลข = id สาขา · ค่าอื่น = ทุกสาขา */
    public static OrderBranchFilter parse(String value) {
        if (value == null || value.isBlank())
            return ALL;
        if ("none".equalsIgnoreCase(value.trim()))
            return UNASSIGNED;
        try {
            return only(Long.parseLong(value.trim()));
        } catch (NumberFormatException e) {
            return ALL;
        }
    }

    public boolean matches(Long orderBranchId) {
        if (this.equals(ALL))
            return true;
        return orderBranchId == null ? unassigned : orderBranchId.equals(branchId);
    }

    /** เงื่อนไข SQL ต่อท้าย WHERE (ขึ้นต้นด้วย AND) — ใช้คู่กับ {@link #sqlArgs()} */
    public String sql(String column) {
        if (this.equals(ALL))
            return "";
        if (branchId == null)
            return " AND " + column + " IS NULL ";
        return unassigned
                ? " AND (" + column + " = ? OR " + column + " IS NULL) "
                : " AND " + column + " = ? ";
    }

    public List<Object> sqlArgs() {
        return branchId == null ? List.of() : List.of(branchId);
    }
}
