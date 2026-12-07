package com.app.my_project.common;

/** ปัดเศษตัวเลขของระบบจัดซื้อ — เงิน 2 ตำแหน่ง / จำนวน 3 ตำแหน่ง (เช่น 2.5 กก.) */
public final class Money {

    private Money() {}

    public static double baht(double value) {
        return Math.round(value * 100) / 100.0;
    }

    public static double qty(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
