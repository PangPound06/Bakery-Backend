package com.app.my_project.common;

import java.util.Arrays;
import java.util.Optional;

/** สถานะ PO — ค่าที่เก็บใน tb_purchase_orders.po_status */
public enum PoStatus {
    PENDING("pending", "รอดำเนินการ"),
    CONFIRMED("confirmed", "ยืนยันแล้ว"),
    DELIVERED("delivered", "ได้รับแล้ว"),
    REJECTED("rejected", "ปฏิเสธ");

    public final String value;
    public final String label;

    PoStatus(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** รับของแล้ว / ปฏิเสธแล้ว = จบ — แก้รายการหรือเปลี่ยนสถานะต่อไม่ได้ */
    public boolean isFinal() {
        return this == DELIVERED || this == REJECTED;
    }

    public static Optional<PoStatus> parse(String value) {
        return Arrays.stream(values()).filter(s -> s.value.equals(value)).findFirst();
    }

    /** แถวเก่าที่ค่าแปลก ถือว่ายังรอดำเนินการ */
    public static PoStatus of(String value) {
        return parse(value).orElse(PENDING);
    }
}
