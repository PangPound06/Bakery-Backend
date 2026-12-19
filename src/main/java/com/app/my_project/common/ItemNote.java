package com.app.my_project.common;

/**
 * หมายเหตุต่อสินค้าที่ลูกค้าพิมพ์ตอนเพิ่มลงตะกร้า (เก็บใน tb_cart / tb_order_items / tb_dinein_order_items)
 */
public final class ItemNote {

    /** ยาวสุดเท่าคอลัมน์ note varchar(200) */
    public static final int MAX_LENGTH = 200;

    private ItemNote() {
    }

    /** ตัดช่องว่างหัวท้าย + รวมบรรทัดเป็นบรรทัดเดียว · ว่าง = null (สินค้าที่ไม่มีหมายเหตุรวมแถวกันได้) */
    public static String normalize(String raw) {
        if (raw == null)
            return null;
        String s = raw.replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? null : s;
    }

    /** ยาวเกินที่เก็บได้ไหม (เช็กหลัง normalize) */
    public static boolean tooLong(String normalized) {
        return normalized != null && normalized.codePointCount(0, normalized.length()) > MAX_LENGTH;
    }
}
