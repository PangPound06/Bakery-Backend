package com.app.my_project.service;

import java.util.List;
import com.app.my_project.common.GeoPoint;

/** ระยะทางที่เหลือ จากตำแหน่งไรเดอร์บนเส้นทางที่วางแผนไว้ */
public final class RouteProgress {

    private RouteProgress() {}

    /**
     * ระยะที่เหลือ = จากไรเดอร์ไปจุดบนเส้นทางที่ใกล้ที่สุด + ระยะตามเส้นทางจากจุดนั้นถึงปลายทาง
     * (หาจุดที่ใกล้ที่สุดจากช่วงหลังของเส้นทางก่อนเมื่อระยะเท่ากัน — ไม่ย้อนกลับไปนับทางที่ผ่านมาแล้ว)
     */
    public static double remainingMeters(List<GeoPoint> route, GeoPoint rider) {
        if (route == null || route.isEmpty())
            return 0;
        int nearest = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < route.size(); i++) {
            double d = rider.distanceTo(route.get(i));
            if (d <= best) {
                best = d;
                nearest = i;
            }
        }
        return best + lengthFrom(route, nearest);
    }

    /** ความยาวเส้นทางทั้งเส้น */
    public static double length(List<GeoPoint> route) {
        return route == null || route.isEmpty() ? 0 : lengthFrom(route, 0);
    }

    private static double lengthFrom(List<GeoPoint> route, int from) {
        double sum = 0;
        for (int i = from + 1; i < route.size(); i++)
            sum += route.get(i - 1).distanceTo(route.get(i));
        return sum;
    }
}
