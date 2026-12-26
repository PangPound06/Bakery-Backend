package com.app.my_project.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.common.GeoPoint;

/**
 * สิ่งที่หน้าติดตาม/หน้าไรเดอร์ต้องแสดง — ค่าที่ไม่มีเป็น null (เช่น order เก่าไม่มีหมุดปลายทาง, ไรเดอร์ยังไม่ส่งตำแหน่ง)
 *
 * @param branchId        สาขาที่รับผิดชอบ order (null = ไม่ระบุ)
 * @param remainingMeters ระยะที่เหลือตามเส้นทาง (นับจากไรเดอร์ ถ้ายังไม่มีตำแหน่งนับจากร้าน)
 * @param speedMps        ความเร็วที่ใช้คิดเวลาถึง (เมตร/วินาที) — หน้าเว็บใช้ค่าเดียวกันกับเส้น OSRM
 * @param speedMeasured   true = เฉลี่ยจากการส่งจริง, false = ค่าประมาณ
 * @param astarNodes      จำนวน node ที่ A* เปิดดู — แสดงในส่วน "เส้นทางนี้คำนวณอย่างไร"
 */
public record DeliveryView(
        Long orderId,
        String ordCode,
        String orderStatus,
        String receiverName,
        String receiverAddress,
        Long branchId,
        String branchName,
        GeoPoint destination,
        GeoPoint origin,
        String originName,
        GeoPoint rider,
        LocalDateTime riderUpdatedAt,
        List<GeoPoint> route,
        String routeSource,
        Double routeMeters,
        Double remainingMeters,
        Double etaSeconds,
        Double speedMps,
        Boolean speedMeasured,
        Double astarMeters,
        Integer astarNodes,
        LocalDateTime startedAt,
        LocalDateTime completedAt) {
}
