package com.app.my_project.common;

import java.util.Arrays;
import java.util.Optional;

/** สถานะการจ่ายเงินให้ Supplier — ค่าที่เก็บใน tb_purchase_orders.payment_status */
public enum PoPayment {
    UNPAID("unpaid", "ยังไม่ชำระ"),
    PAID("paid", "ชำระแล้ว"),
    /** ไม่ต้องจ่าย — ตั้งให้อัตโนมัติเมื่อ PO ถูกปฏิเสธ */
    CANCELLED("cancelled", "ยกเลิก");

    public final String value;
    public final String label;

    PoPayment(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static Optional<PoPayment> parse(String value) {
        return Arrays.stream(values()).filter(p -> p.value.equals(value)).findFirst();
    }

    public static PoPayment of(String value) {
        return parse(value).orElse(UNPAID);
    }
}
