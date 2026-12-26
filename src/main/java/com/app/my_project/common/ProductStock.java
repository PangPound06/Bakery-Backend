package com.app.my_project.common;

/**
 * กติกาเดียวของคำว่า "เหลือกี่ชิ้น" เมื่อแต่ละสาขามีสต็อกของตัวเอง (BUSINESS_RULES.md ข้อ 16)
 *
 * tb_products."stockQuantity" = {@link #FRESH} → สินค้าทำสด ไม่นับสต็อก ทุกสาขาขายได้
 * นอกนั้นจำนวนจริงอยู่ที่ tb_branch_stock (ไม่มีแถว = 0) และ "stockQuantity" เป็นยอดรวมทุกสาขา
 */
public final class ProductStock {

    /** สินค้าทำสด */
    public static final long FRESH = 9999L;
    /** ยอดรวมที่เก็บได้มากสุด — ไม่ให้ไปชนกับ FRESH */
    public static final int MAX_COUNTED = 9998;

    private ProductStock() {
    }

    /**
     * SQL จำนวนที่ order หนึ่งใบซื้อได้ของสินค้า (ตาราง tb_products ต้องใช้ alias p)
     *
     * @param branchId สาขาที่จะตัดของ · null = ยังไม่รู้สาขา (ลูกค้าออนไลน์) → สาขาที่เปิดอยู่ซึ่งมีมากที่สุด
     *                 เพราะ order หนึ่งใบออกจากสาขาเดียว เอายอดรวมมาโชว์แล้วจะสั่งไม่ได้จริง
     */
    public static String sellableSql(Long branchId) {
        String quantity = branchId == null
                ? "SELECT MAX(bs.quantity) FROM tb_branch_stock bs JOIN tb_store_branch b ON b.id = bs.branch_id "
                        + "WHERE bs.product_id = p.id AND b.active = true"
                : "SELECT bs.quantity FROM tb_branch_stock bs WHERE bs.product_id = p.id AND bs.branch_id = " + branchId;
        return "(CASE WHEN p.\"stockQuantity\" = " + FRESH + " THEN " + FRESH
                + " ELSE COALESCE((" + quantity + "), 0) END)";
    }
}
