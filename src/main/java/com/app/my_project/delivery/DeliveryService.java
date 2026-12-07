package com.app.my_project.delivery;

import com.app.my_project.common.Fulfillment;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.OrderRepository;
import com.app.my_project.service.OrderService;
import com.app.my_project.service.PaymentStateService;
import com.app.my_project.service.StoreBranchService;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * ระบบติดตามการจัดส่ง (BUSINESS_RULES.md ข้อ 11)
 *
 * ไรเดอร์ (บัญชีแอดมิน) กด "เริ่มจัดส่ง" → order เป็น shipping + วางเส้นทาง → ส่งตำแหน่งจากมือถือเรื่อย ๆ
 * → กด "ส่งสำเร็จ" → order เป็น delivered · ลูกค้าดูได้เฉพาะช่วง shipping ของ order แบบจัดส่งของตัวเอง
 *
 * เปลี่ยนสถานะผ่าน OrderService.updateStatus เท่านั้น (กติกาเดิม: order ที่ยังไม่จ่ายห้ามไปขั้นจัดส่ง)
 * การแจ้งเตือนลูกค้าเกิดเองจากระบบแจ้งเตือน (ข้อ 10)
 */
@Service
public class DeliveryService {

    public static final String SHIPPING = "shipping";
    public static final String DELIVERED = "delivered";
    /** สถานะที่พร้อมออกส่ง */
    static final Set<String> READY = Set.of("confirmed", "preparing");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public enum Outcome { OK, NOT_FOUND, NOT_DELIVERY, NOT_READY, NOT_SHIPPING, PAYMENT_REQUIRED, INVALID_LOCATION }

    /** view มีค่าเมื่อ outcome = OK */
    public record Result(Outcome outcome, DeliveryView view) {
        static Result of(Outcome o) { return new Result(o, null); }
    }

    private final OrderRepository orders;
    private final OrderService orderService;
    private final StoreBranchService branches;
    private final DeliveryTrackingRepository tracking;
    private final RoutePlanner planner;

    public DeliveryService(OrderRepository orders, OrderService orderService, StoreBranchService branches,
            DeliveryTrackingRepository tracking, RoutePlanner planner) {
        this.orders = orders;
        this.orderService = orderService;
        this.branches = branches;
        this.tracking = tracking;
        this.planner = planner;
    }

    /** งานของไรเดอร์: order จัดส่งที่จ่ายแล้ว รอออกส่งหรือกำลังส่ง */
    public List<DeliveryView> jobs() {
        Set<String> statuses = Set.of("confirmed", "preparing", SHIPPING);
        return orders.findByOrderTypeAndPaymentStatusAndOrderStatusInOrderByCreatedAtAsc(
                        "online", PaymentStateService.PAID, statuses).stream()
                .filter(DeliveryService::isDelivery)
                .map(o -> view(o, tracking.findById(o.getId()).orElse(null)))
                .toList();
    }

    /** ไรเดอร์กดเริ่มจัดส่ง — กดซ้ำได้ (order ที่กำลังส่งอยู่แล้วแค่คืนข้อมูลเดิม) */
    public Result start(Long orderId) {
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return Result.of(Outcome.NOT_FOUND);
        OrderEntity order = found.get();
        if (!isDelivery(order))
            return Result.of(Outcome.NOT_DELIVERY);

        if (!SHIPPING.equals(order.getOrderStatus())) {
            if (!READY.contains(order.getOrderStatus()))
                return Result.of(Outcome.NOT_READY);
            if (orderService.updateStatus(orderId, SHIPPING, null) != OrderService.UpdateStatusResult.SUCCESS)
                return Result.of(Outcome.PAYMENT_REQUIRED);
            order.setOrderStatus(SHIPPING);
        }
        return new Result(Outcome.OK, view(order, ensureTracking(order).orElse(null)));
    }

    /** ตำแหน่งล่าสุดจากมือถือไรเดอร์ — รับเฉพาะ order ที่กำลังส่ง */
    public Result updateLocation(Long orderId, GeoPoint at) {
        if (at == null || !at.insideThailand())
            return Result.of(Outcome.INVALID_LOCATION);
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return Result.of(Outcome.NOT_FOUND);
        OrderEntity order = found.get();
        if (!SHIPPING.equals(order.getOrderStatus()))
            return Result.of(Outcome.NOT_SHIPPING);

        Optional<DeliveryTrackingEntity> row = ensureTracking(order);
        row.ifPresent(t -> {
            t.moveRider(at, LocalDateTime.now());
            tracking.save(t);
        });
        return new Result(Outcome.OK, view(order, row.orElse(null)));
    }

    /** ไรเดอร์กดส่งสำเร็จ */
    public Result complete(Long orderId) {
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return Result.of(Outcome.NOT_FOUND);
        OrderEntity order = found.get();
        if (!SHIPPING.equals(order.getOrderStatus()))
            return Result.of(Outcome.NOT_SHIPPING);
        if (orderService.updateStatus(orderId, DELIVERED, null) != OrderService.UpdateStatusResult.SUCCESS)
            return Result.of(Outcome.PAYMENT_REQUIRED);
        order.setOrderStatus(DELIVERED);

        Optional<DeliveryTrackingEntity> row = tracking.findById(orderId);
        row.ifPresent(t -> {
            t.complete(LocalDateTime.now());
            tracking.save(t);
        });
        return new Result(Outcome.OK, view(order, row.orElse(null)));
    }

    /** หน้าติดตามของลูกค้า (ตรวจสิทธิ์เจ้าของที่ controller แล้ว) — order ที่กำลังส่งแต่ยังไม่มีเส้นทางจะวางให้ตอนนี้ */
    public Optional<DeliveryView> track(OrderEntity order) {
        if (!isDelivery(order))
            return Optional.empty();
        DeliveryTrackingEntity row = SHIPPING.equals(order.getOrderStatus())
                ? ensureTracking(order).orElse(null)
                : tracking.findById(order.getId()).orElse(null);
        return Optional.of(view(order, row));
    }

    public Optional<OrderEntity> findByOrdCode(String ordCode) {
        return orders.findByOrdCode(ordCode);
    }

    static boolean isDelivery(OrderEntity o) {
        return "online".equalsIgnoreCase(o.getOrderType())
                && Fulfillment.parse(o.getFulfillment()).orElse(Fulfillment.DELIVERY) == Fulfillment.DELIVERY;
    }

    /**
     * แถวติดตามของ order (สร้าง + วางเส้นทางครั้งแรกถ้ายังไม่มี)
     * synchronized กันสองคำขอพร้อมกันวางเส้นทางซ้ำ — ไม่เปิด transaction ค้างไว้ระหว่างเรียก API ภายนอก
     */
    synchronized Optional<DeliveryTrackingEntity> ensureTracking(OrderEntity order) {
        Optional<DeliveryTrackingEntity> existing = tracking.findById(order.getId());
        if (existing.isPresent())
            return existing;

        GeoPoint destination = destinationOf(order);
        Optional<StoreBranchEntity> branch = originBranch(destination);
        if (branch.isEmpty())
            return Optional.empty(); // ยังไม่มีสาขาที่ตั้งพิกัดไว้ — ไม่มีจุดเริ่มต้น จึงยังติดตามไม่ได้

        GeoPoint origin = new GeoPoint(branch.get().getLatitude(), branch.get().getLongitude());
        DeliveryTrackingEntity row = new DeliveryTrackingEntity(order.getId(), branch.get().getId(), origin,
                LocalDateTime.now());
        if (destination != null) {
            RoutePlanner.Plan plan = planner.plan(origin, destination);
            row.applyPlan(toJson(plan.path()), plan);
        }
        return Optional.of(tracking.save(row));
    }

    /** สาขาที่ใกล้ลูกค้าที่สุด (ที่มีพิกัด) — ไม่มีหมุดลูกค้า = สาขาแรกที่มีพิกัด */
    private Optional<StoreBranchEntity> originBranch(GeoPoint destination) {
        return branches.listActive().stream()
                .filter(b -> b.getLatitude() != null && b.getLongitude() != null)
                .min(Comparator.comparingDouble(b -> destination == null ? 0
                        : destination.distanceTo(new GeoPoint(b.getLatitude(), b.getLongitude()))));
    }

    private static GeoPoint destinationOf(OrderEntity o) {
        return GeoPoint.ofNullable(o.getDeliveryLat(), o.getDeliveryLng());
    }

    private DeliveryView view(OrderEntity order, DeliveryTrackingEntity t) {
        GeoPoint destination = destinationOf(order);
        if (t == null)
            return new DeliveryView(order.getId(), order.getOrdCode(), order.getOrderStatus(), order.getReceiverName(),
                    order.getReceiverAddress(), destination, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null);

        List<GeoPoint> route = fromJson(t.getRouteJson());
        GeoPoint from = t.rider() != null ? t.rider() : t.origin();
        Double remaining = route.isEmpty() ? null
                : t.isCompleted() ? 0.0 : RouteProgress.remainingMeters(route, from);
        Double eta = remaining == null ? null
                : RouteProgress.etaSeconds(remaining, t.getOrsDistanceM(), t.getOrsDurationS());
        String originName = t.getOriginBranchId() == null ? null
                : branches.findById(t.getOriginBranchId()).map(StoreBranchEntity::getName).orElse(null);

        return new DeliveryView(order.getId(), order.getOrdCode(), order.getOrderStatus(), order.getReceiverName(),
                order.getReceiverAddress(), destination, t.origin(), originName, t.rider(), t.getRiderUpdatedAt(),
                route, t.getRouteSource(), t.getRouteDistanceM(), remaining, eta, t.getAstarDistanceM(),
                t.getAstarNodes(), t.getOrsDistanceM(), t.getOrsDurationS(), t.getStartedAt(), t.getCompletedAt());
    }

    static String toJson(List<GeoPoint> path) {
        return JSON.writeValueAsString(path.stream().map(p -> new double[] { p.lat(), p.lng() }).toList());
    }

    static List<GeoPoint> fromJson(String json) {
        if (json == null || json.isBlank())
            return List.of();
        List<double[]> raw = JSON.readValue(json, new TypeReference<List<double[]>>() {});
        return raw.stream().map(p -> new GeoPoint(p[0], p[1])).toList();
    }
}
