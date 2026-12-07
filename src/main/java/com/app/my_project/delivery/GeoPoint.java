package com.app.my_project.delivery;

/** จุดบนแผนที่ (องศา WGS84) */
public record GeoPoint(double lat, double lng) {

    private static final double EARTH_RADIUS_M = 6_371_000;

    /** กรอบประเทศไทยแบบหยาบ — กันพิกัดผิดพลาด (0,0) หรือสลับ lat/lng */
    private static final double TH_MIN_LAT = 5.5, TH_MAX_LAT = 20.5, TH_MIN_LNG = 97.3, TH_MAX_LNG = 105.7;

    /** ระยะทางเส้นตรงบนผิวโลก (haversine) หน่วยเมตร — ใช้เป็น heuristic ของ A* ด้วย */
    public double distanceTo(GeoPoint o) {
        double dLat = Math.toRadians(o.lat - lat);
        double dLng = Math.toRadians(o.lng - lng);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(o.lat))
                        * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public boolean insideThailand() {
        return lat >= TH_MIN_LAT && lat <= TH_MAX_LAT && lng >= TH_MIN_LNG && lng <= TH_MAX_LNG;
    }

    /** null ถ้าค่าใดค่าหนึ่งหาย */
    public static GeoPoint ofNullable(Double lat, Double lng) {
        return lat == null || lng == null ? null : new GeoPoint(lat, lng);
    }
}
