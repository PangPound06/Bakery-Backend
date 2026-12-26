package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.common.CurrentUser;
import com.app.my_project.common.GeoPoint;
import com.app.my_project.dto.response.DeliveryView;
import com.app.my_project.service.DeliveryService;
import com.app.my_project.service.OrderBranchService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * ระบบติดตามการจัดส่ง
 *
 * ลูกค้า:  GET  /api/delivery/track/{ordCode}             — เฉพาะเจ้าของ order (หรือแอดมิน)
 * ไรเดอร์: GET  /api/admin/delivery/jobs                   — /api/admin/** เป็นแอดมินเท่านั้น (SecurityConfig)
 *          (พนักงานประจำสาขาเห็นและทำงานได้เฉพาะสาขาตัวเอง — ข้อ 15)
 *          POST /api/admin/delivery/{orderId}/start
 *          POST /api/admin/delivery/{orderId}/location     { lat, lng }
 *          POST /api/admin/delivery/{orderId}/route        { path: [[lat, lng], ...], nodes } ผล A* จากเครื่องไรเดอร์
 *          POST /api/admin/delivery/{orderId}/complete
 */
@RestController
@RequestMapping("/api")
public class DeliveryController {

    private final DeliveryService delivery;
    private final CurrentUser currentUser;
    private final OrderBranchService orderBranches;

    public DeliveryController(DeliveryService delivery, CurrentUser currentUser, OrderBranchService orderBranches) {
        this.delivery = delivery;
        this.currentUser = currentUser;
        this.orderBranches = orderBranches;
    }

    @GetMapping("/delivery/track/{ordCode}")
    public ResponseEntity<Map<String, Object>> track(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable String ordCode) {
        Optional<DeliveryView> view = delivery.findByOrdCode(ordCode)
                .filter(o -> currentUser.isAdminOrOwner(auth, o.getEmail()))
                .flatMap(delivery::track);
        // ไม่ใช่ของเรา / ไม่มี / ไม่ใช่แบบจัดส่ง → 404 เหมือนกันหมด ไม่บอกว่ามีเลขนี้อยู่จริง
        return view.map(v -> ApiResponse.ok(Map.of("delivery", toJson(v))))
                .orElseGet(() -> ApiResponse.notFound("ไม่พบการจัดส่งของคำสั่งซื้อนี้"));
    }

    @GetMapping("/admin/delivery/jobs")
    public ResponseEntity<Map<String, Object>> jobs(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(required = false) String branch) {
        return orderBranches.filterFor(auth, branch)
                .map(filter -> {
                    List<Map<String, Object>> items = delivery.jobs(filter).stream().map(DeliveryController::toJson).toList();
                    return ApiResponse.ok(Map.of("jobs", items));
                })
                .orElseGet(ApiResponse::forbidden);
    }

    @PostMapping("/admin/delivery/{orderId}/start")
    public ResponseEntity<Map<String, Object>> start(
            @RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long orderId) {
        return forOrder(auth, orderId, () -> respond(delivery.start(orderId)));
    }

    @PostMapping("/admin/delivery/{orderId}/location")
    public ResponseEntity<Map<String, Object>> location(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long orderId, @RequestBody Map<String, Object> body) {
        return forOrder(auth, orderId, () -> respond(delivery.updateLocation(orderId,
                GeoPoint.ofNullable(number(body.get("lat")), number(body.get("lng"))))));
    }

    @PostMapping("/admin/delivery/{orderId}/route")
    public ResponseEntity<Map<String, Object>> route(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long orderId, @RequestBody AstarRoute body) {
        return forOrder(auth, orderId, () -> respond(delivery.saveAstar(orderId, body.points(), body.nodes())));
    }

    /** พิกัดที่ผิดรูปทำให้ทั้งเส้นใช้ไม่ได้ (คืนรายการว่าง → เส้นทางไม่ถูกต้อง) */
    record AstarRoute(List<double[]> path, int nodes) {
        List<GeoPoint> points() {
            if (path == null || path.stream().anyMatch(p -> p == null || p.length != 2))
                return List.of();
            return path.stream().map(p -> new GeoPoint(p[0], p[1])).toList();
        }
    }

    @PostMapping("/admin/delivery/{orderId}/complete")
    public ResponseEntity<Map<String, Object>> complete(
            @RequestHeader(value = "Authorization", required = false) String auth, @PathVariable Long orderId) {
        return forOrder(auth, orderId, () -> respond(delivery.complete(orderId)));
    }

    /** ชั้นที่สองต่อจาก SecurityConfig — แอดมินที่ยังมีตัวตนอยู่ และ order ไม่ใช่ของสาขาอื่น */
    private ResponseEntity<Map<String, Object>> forOrder(String auth, Long orderId,
            Supplier<ResponseEntity<Map<String, Object>>> handler) {
        if (!currentUser.isAdmin(auth))
            return ApiResponse.forbidden();
        if (orderBranches.isOtherBranch(auth, orderId))
            return ApiResponse.error(HttpStatus.FORBIDDEN, "คำสั่งซื้อนี้เป็นของสาขาอื่น");
        return handler.get();
    }

    private static ResponseEntity<Map<String, Object>> respond(DeliveryService.Result r) {
        return switch (r.outcome()) {
            case OK -> ApiResponse.ok(Map.of("delivery", toJson(r.view())));
            case NOT_FOUND -> ApiResponse.notFound("ไม่พบคำสั่งซื้อ");
            case NOT_DELIVERY -> ApiResponse.badRequest("คำสั่งซื้อนี้เป็นแบบมารับที่ร้าน ไม่ต้องจัดส่ง");
            case NOT_READY -> ApiResponse.error(HttpStatus.CONFLICT, "คำสั่งซื้อนี้ยังไม่พร้อมออกส่ง (ต้องยืนยัน/เตรียมสินค้าก่อน)");
            case NOT_SHIPPING -> ApiResponse.error(HttpStatus.CONFLICT, "คำสั่งซื้อนี้ไม่ได้อยู่ระหว่างจัดส่ง");
            case PAYMENT_REQUIRED -> ApiResponse.error(HttpStatus.CONFLICT, "คำสั่งซื้อนี้ยังไม่ได้ชำระเงิน");
            case INVALID_LOCATION -> ApiResponse.badRequest("ตำแหน่งไม่ถูกต้อง");
            case INVALID_ROUTE -> ApiResponse.badRequest("เส้นทางไม่ถูกต้อง");
        };
    }

    private static Double number(Object v) {
        if (v instanceof Number n && Double.isFinite(n.doubleValue()))
            return n.doubleValue();
        return null;
    }

    static Map<String, Object> toJson(DeliveryView v) {
        Map<String, Object> m = new HashMap<>();
        m.put("orderId", v.orderId());
        m.put("ordCode", v.ordCode());
        m.put("orderStatus", v.orderStatus());
        m.put("receiverName", v.receiverName());
        m.put("receiverAddress", v.receiverAddress());
        m.put("branchId", v.branchId());
        m.put("branchName", v.branchName());
        m.put("destination", point(v.destination()));
        m.put("origin", point(v.origin()));
        m.put("originName", v.originName());
        m.put("rider", point(v.rider()));
        m.put("riderUpdatedAt", iso(v.riderUpdatedAt()));
        m.put("route", v.route() == null ? null : v.route().stream().map(p -> List.of(p.lat(), p.lng())).toList());
        m.put("routeSource", v.routeSource());
        m.put("routeMeters", v.routeMeters());
        m.put("remainingMeters", v.remainingMeters());
        m.put("etaSeconds", v.etaSeconds());
        m.put("speedMps", v.speedMps());
        m.put("speedMeasured", v.speedMeasured());
        m.put("astarMeters", v.astarMeters());
        m.put("astarNodes", v.astarNodes());
        m.put("startedAt", iso(v.startedAt()));
        m.put("completedAt", iso(v.completedAt()));
        return m;
    }

    /** เวลาพร้อม offset (แอปตั้งโซน Asia/Bangkok) — หน้าเว็บแปลงได้ถูกไม่ว่าเครื่องอยู่โซนไหน */
    private static String iso(LocalDateTime t) {
        return t == null ? null : t.atZone(ZoneId.systemDefault()).toOffsetDateTime().toString();
    }

    private static Map<String, Double> point(GeoPoint p) {
        return p == null ? null : Map.of("lat", p.lat(), "lng", p.lng());
    }
}
