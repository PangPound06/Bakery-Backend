package com.app.my_project.service;

import com.app.my_project.common.Fulfillment;
import com.app.my_project.common.GeoPoint;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.dto.response.DeliveryView;
import com.app.my_project.entity.DeliveryTrackingEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.DeliveryTrackingRepository;
import com.app.my_project.repository.OrderRepository;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * ระบบติดตามการจัดส่ง (BUSINESS_RULES.md ข้อ 11)
 *
 * ไรเดอร์ (บัญชีแอดมิน) กด "เริ่มจัดส่ง" → order เป็น shipping + วางเส้นทาง → ส่งตำแหน่งจากมือถือเรื่อย ๆ
 * → กด "ส่งสำเร็จ" → order เป็น delivered · ลูกค้าดูได้เฉพาะช่วง shipping ของ order แบบจัดส่งของตัวเอง
 *
 * เปลี่ยนสถานะผ่าน OrderService.updateDeliveryStatus เท่านั้น (กติกาเดิม: order ที่ยังไม่จ่ายห้ามไปขั้นจัดส่ง)
 * การแจ้งเตือนลูกค้าเกิดเองจากระบบแจ้งเตือน (ข้อ 10)
 */
@Service
public class DeliveryService {

    public static final String SHIPPING = "shipping";
    public static final String DELIVERED = "delivered";
    /** สถานะที่พร้อมออกส่ง */
    static final Set<String> READY = Set.of("confirmed", "preparing");

    /** เส้นทาง A* จากเครื่องไรเดอร์: จำนวนจุดสูงสุด และปลายเส้นห่างจากร้าน/บ้านได้ไม่เกินนี้ */
    static final int MAX_ROUTE_POINTS = 5_000;
    static final double END_TOLERANCE_M = 50;
    /** ไรเดอร์ขยับไปได้ระหว่างที่เครื่องกำลังคำนวณเส้นใหม่ */
    static final double RIDER_TOLERANCE_M = 500;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public enum Outcome { OK, NOT_FOUND, NOT_DELIVERY, NOT_READY, NOT_SHIPPING, PAYMENT_REQUIRED, INVALID_LOCATION, INVALID_ROUTE }

    /** view มีค่าเมื่อ outcome = OK */
    public record Result(Outcome outcome, DeliveryView view) {
        static Result of(Outcome o) { return new Result(o, null); }
    }

    private final OrderRepository orders;
    private final OrderService orderService;
    private final StoreBranchService branches;
    private final DeliveryTrackingRepository tracking;
    private final RoutePlanner planner;
    private final RiderSpeed riderSpeed;

    public DeliveryService(OrderRepository orders, OrderService orderService, StoreBranchService branches,
            DeliveryTrackingRepository tracking, RoutePlanner planner, RiderSpeed riderSpeed) {
        this.orders = orders;
        this.orderService = orderService;
        this.branches = branches;
        this.tracking = tracking;
        this.planner = planner;
        this.riderSpeed = riderSpeed;
    }

    /** งานของไรเดอร์ในสาขาที่ขอ: order จัดส่งที่จ่ายแล้ว รอออกส่งหรือกำลังส่ง */
    public List<DeliveryView> jobs(OrderBranchFilter branch) {
        Map<Long, String> names = branches.names();
        Set<String> statuses = Set.of("confirmed", "preparing", SHIPPING);
        return orders.findByOrderTypeAndPaymentStatusAndOrderStatusInOrderByCreatedAtAsc(
                        "online", PaymentStateService.PAID, statuses).stream()
                .filter(DeliveryService::isDelivery)
                .filter(o -> branch.matches(o.getBranchId()))
                .map(o -> view(o, tracking.findById(o.getId()).orElse(null), names))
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
            if (orderService.updateDeliveryStatus(orderId, SHIPPING) != OrderService.UpdateStatusResult.SUCCESS)
                return Result.of(Outcome.PAYMENT_REQUIRED);
            order.setOrderStatus(SHIPPING);
        }
        return new Result(Outcome.OK, view(order, ensureTracking(order).orElse(null)));
    }

    /**
     * ตำแหน่งล่าสุดจากมือถือไรเดอร์ — รับเฉพาะ order ที่กำลังส่ง
     * synchronized: เซฟทั้งแถว จึงห้ามซ้อนกับ {@link #saveAstar} (เส้นทางหรือตำแหน่งจะถูกทับด้วยค่าเก่า)
     */
    public synchronized Result updateLocation(Long orderId, GeoPoint at) {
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

    /**
     * เส้นทาง A* จากเครื่องไรเดอร์ (my-app/lib/delivery/astar.ts) — ใช้เมื่อ server ดึงข้อมูลถนนมาคำนวณเองไม่ได้
     *
     * เส้นเริ่มที่สาขา = วางแผนครั้งแรก: เก็บเป็นเส้นทางของการจัดส่ง พร้อมระยะและจำนวน node
     * เส้นเริ่มที่ไรเดอร์ = ออกนอกเส้นทาง: เปลี่ยนเป็นเส้นใหม่ ลูกค้าเห็นในรอบดึงข้อมูลถัดไป
     * ระยะทางคิดใหม่จากเส้นที่ส่งมา ไม่รับตัวเลขจากหน้าเว็บ · ทุกเส้นต้องจบที่หมุดลูกค้าของ order นี้
     *
     * @param path  จุดเริ่ม → จุดบนถนน → บ้านลูกค้า
     * @param nodes จำนวน node ที่ A* เปิดดู
     */
    public synchronized Result saveAstar(Long orderId, List<GeoPoint> path, int nodes) {
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return Result.of(Outcome.NOT_FOUND);
        OrderEntity order = found.get();
        Optional<DeliveryTrackingEntity> row = tracking.findById(orderId);
        if (!SHIPPING.equals(order.getOrderStatus()) || row.isEmpty())
            return Result.of(Outcome.NOT_SHIPPING);
        DeliveryTrackingEntity t = row.get();
        if (nodes < 1 || !endsAt(path, destinationOf(order)))
            return Result.of(Outcome.INVALID_ROUTE);

        GeoPoint start = path.getFirst();
        if (start.distanceTo(t.origin()) <= END_TOLERANCE_M) {
            double roadMeters = RouteProgress.length(path.subList(1, path.size() - 1));
            t.planAstar(toJson(path), RouteProgress.length(path), roadMeters, nodes);
        } else if (t.rider() != null && start.distanceTo(t.rider()) <= RIDER_TOLERANCE_M) {
            t.rerouteAstar(toJson(path));
        } else {
            return Result.of(Outcome.INVALID_ROUTE);
        }
        return new Result(Outcome.OK, view(order, tracking.save(t)));
    }

    private static boolean endsAt(List<GeoPoint> path, GeoPoint destination) {
        return destination != null && path.size() >= 3 && path.size() <= MAX_ROUTE_POINTS
                && path.stream().allMatch(GeoPoint::insideThailand)
                && path.getLast().distanceTo(destination) <= END_TOLERANCE_M;
    }

    /** ไรเดอร์กดส่งสำเร็จ */
    public Result complete(Long orderId) {
        Optional<OrderEntity> found = orders.findById(orderId);
        if (found.isEmpty())
            return Result.of(Outcome.NOT_FOUND);
        OrderEntity order = found.get();
        if (!SHIPPING.equals(order.getOrderStatus()))
            return Result.of(Outcome.NOT_SHIPPING);
        if (orderService.updateDeliveryStatus(orderId, DELIVERED) != OrderService.UpdateStatusResult.SUCCESS)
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
        return Fulfillment.isHomeDelivery(o.getOrderType(), o.getFulfillment());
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
        Optional<StoreBranchEntity> branch = originBranch(order, destination);
        if (branch.isEmpty())
            return Optional.empty(); // ยังไม่มีสาขาที่ตั้งพิกัดไว้ — ไม่มีจุดเริ่มต้น จึงยังติดตามไม่ได้

        if (order.getBranchId() == null) { // order ก่อนมีระบบสาขา — บันทึกไว้ให้รายงานแยกสาขาได้
            order.setBranchId(branch.get().getId());
            orders.assignBranch(order.getId(), order.getBranchId());
        }

        GeoPoint origin = new GeoPoint(branch.get().getLatitude(), branch.get().getLongitude());
        DeliveryTrackingEntity row = new DeliveryTrackingEntity(order.getId(), branch.get().getId(), origin,
                LocalDateTime.now());
        if (destination != null) {
            RoutePlanner.Plan plan = planner.plan(origin, destination);
            row.applyPlan(toJson(plan.path()), plan);
        }
        return Optional.of(tracking.save(row));
    }

    /** ออกจากสาขาที่รับผิดชอบ order — ไม่ระบุ/ถูกลบ/ไม่มีพิกัด ใช้สาขาที่ใกล้ลูกค้าที่สุด */
    private Optional<StoreBranchEntity> originBranch(OrderEntity order, GeoPoint destination) {
        return Optional.ofNullable(order.getBranchId())
                .flatMap(branches::findById)
                .filter(b -> b.getLatitude() != null && b.getLongitude() != null)
                .or(() -> branches.nearestTo(destination));
    }

    private static GeoPoint destinationOf(OrderEntity o) {
        return GeoPoint.ofNullable(o.getDeliveryLat(), o.getDeliveryLng());
    }

    private DeliveryView view(OrderEntity order, DeliveryTrackingEntity t) {
        return view(order, t, branches.names());
    }

    private DeliveryView view(OrderEntity order, DeliveryTrackingEntity t, Map<Long, String> branchNames) {
        GeoPoint destination = destinationOf(order);
        String branchName = StoreBranchService.displayName(branchNames, order.getBranchId());
        if (t == null)
            return new DeliveryView(order.getId(), order.getOrdCode(), order.getOrderStatus(), order.getReceiverName(),
                    order.getReceiverAddress(), order.getBranchId(), branchName, destination, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null);

        List<GeoPoint> route = fromJson(t.getRouteJson());
        GeoPoint from = t.rider() != null ? t.rider() : t.origin();
        Double remaining = route.isEmpty() ? null
                : t.isCompleted() ? 0.0 : RouteProgress.remainingMeters(route, from);
        RiderSpeed.Average speed = riderSpeed.average();
        Double eta = remaining == null ? null : remaining / speed.metersPerSecond();
        String originName = t.getOriginBranchId() == null ? null : branchNames.get(t.getOriginBranchId());

        return new DeliveryView(order.getId(), order.getOrdCode(), order.getOrderStatus(), order.getReceiverName(),
                order.getReceiverAddress(), order.getBranchId(), branchName, destination, t.origin(), originName,
                t.rider(), t.getRiderUpdatedAt(), route, t.getRouteSource(), t.getRouteDistanceM(), remaining, eta,
                speed.metersPerSecond(), speed.measured(), t.getAstarDistanceM(), t.getAstarNodes(), t.getStartedAt(), t.getCompletedAt());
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
