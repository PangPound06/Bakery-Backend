package com.app.my_project.service;

import java.util.List;
import com.app.my_project.common.GeoPoint;

/** ระยะทางที่เหลือและเวลาถึงโดยประมาณ จากตำแหน่งไรเดอร์บนเส้นทางที่วางแผนไว้ */
public final class RouteProgress {

    /** ความเร็วเฉลี่ยมอเตอร์ไซค์ในเมือง (25 กม./ชม.) ใช้เมื่อไม่มีเวลาจาก OpenRouteService */
    static final double DEFAULT_SPEED_MPS = 25_000.0 / 3600;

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

    /**
     * เวลาที่เหลือ (วินาที) — ใช้ความเร็วเฉลี่ยจาก OpenRouteService ถ้ามี ไม่งั้นใช้ค่าเริ่มต้น
     */
    public static double etaSeconds(double remainingMeters, Double orsMeters, Double orsSeconds) {
        double speed = orsMeters != null && orsSeconds != null && orsSeconds > 0 && orsMeters > 0
                ? orsMeters / orsSeconds
                : DEFAULT_SPEED_MPS;
        return remainingMeters / speed;
    }
}
