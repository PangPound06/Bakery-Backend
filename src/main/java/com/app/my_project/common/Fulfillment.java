package com.app.my_project.common;

import java.util.Arrays;
import java.util.Optional;

/**
 * ลูกค้ารับสินค้าออนไลน์แบบไหน — ค่าที่เก็บใน tb_orders.fulfillment
 *
 * order เก่าก่อนมีคอลัมน์นี้ (null) ถือเป็นจัดส่ง
 */
public enum Fulfillment {
    /** ส่งถึงที่อยู่ลูกค้า — คิดค่าส่งตาม PricingService.shippingFor */
    DELIVERY("delivery"),
    /** ลูกค้ามารับที่สาขา — ไม่มีค่าส่ง ไม่ต้องกรอกที่อยู่ */
    PICKUP("pickup");

    private final String value;

    Fulfillment(String value) {
        this.value = value;
    }

    /** ค่าที่เก็บในฐานข้อมูลและรับจาก frontend */
    public String value() {
        return value;
    }

    /**
     * order ออนไลน์แบบจัดส่งถึงบ้าน (ไม่ใช่มารับที่ร้าน) — ช่วงกำลังจัดส่ง/จัดส่งสำเร็จเป็นงานของไรเดอร์ (ระบบจัดส่ง)
     * fulfillment ว่าง = order เก่า ถือเป็นจัดส่ง
     */
    public static boolean isHomeDelivery(String orderType, String fulfillment) {
        return "online".equalsIgnoreCase(orderType) && parse(fulfillment).orElse(DELIVERY) == DELIVERY;
    }

    /** ไม่ส่งมา = จัดส่ง (พฤติกรรมเดิม) / ค่าที่ไม่รู้จัก = empty */
    public static Optional<Fulfillment> parse(String raw) {
        if (raw == null || raw.isBlank())
            return Optional.of(DELIVERY);
        return Arrays.stream(values()).filter(f -> f.value.equalsIgnoreCase(raw.trim())).findFirst();
    }
}
