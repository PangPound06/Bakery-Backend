package com.app.my_project.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** เงื่อนไขชำระของ Supplier ("ชำระทันที", "Net 15 วัน", ...) → จำนวนวันเครดิต */
public final class PaymentTerms {

    private static final Pattern DAYS = Pattern.compile("\\d+");

    private PaymentTerms() {}

    /** ไม่มีตัวเลข (เช่น "ชำระทันที") หรือไม่ได้ตั้ง = 0 วัน */
    public static int days(String terms) {
        if (terms == null) return 0;
        Matcher m = DAYS.matcher(terms);
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }
}
