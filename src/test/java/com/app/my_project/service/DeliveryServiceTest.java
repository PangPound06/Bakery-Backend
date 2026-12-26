package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.entity.DeliveryTrackingEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.StoreBranchEntity;
import com.app.my_project.repository.DeliveryTrackingRepository;
import com.app.my_project.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** กติกาการจัดส่ง: เฉพาะ order จัดส่งที่พร้อมส่ง · เปลี่ยนสถานะผ่าน OrderService · ออกจากสาขาที่รับผิดชอบ order */
@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    @Mock private OrderRepository orders;
    @Mock private OrderService orderService;
    @Mock private StoreBranchService branches;
    @Mock private DeliveryTrackingRepository tracking;
    @Mock private RoutePlanner planner;

    private DeliveryService service;

    private final GeoPoint home = new GeoPoint(13.75, 100.50);

    @BeforeEach
    void setUp() {
        service = new DeliveryService(orders, orderService, branches, tracking, planner, new RiderSpeed(tracking));
    }

    private OrderEntity order(String status, String fulfillment) {
        OrderEntity o = new OrderEntity();
        o.setId(7L);
        o.setOrdCode("ORD7");
        o.setOrderType("online");
        o.setFulfillment(fulfillment);
        o.setPaymentStatus("paid");
        o.setOrderStatus(status);
        o.setDeliveryLat(home.lat());
        o.setDeliveryLng(home.lng());
        lenient().when(orders.findById(7L)).thenReturn(Optional.of(o));
        return o;
    }

    private static StoreBranchEntity branch(long id, double lat, double lng) {
        StoreBranchEntity b = new StoreBranchEntity();
        b.setId(id);
        b.setLatitude(lat);
        b.setLongitude(lng);
        b.setActive(true);
        return b;
    }

    @Test
    @DisplayName("มารับที่ร้าน → ไม่มีการจัดส่ง และไม่แตะสถานะ")
    void pickup_rejected() {
        order("preparing", "pickup");
        assertThat(service.start(7L).outcome()).isEqualTo(DeliveryService.Outcome.NOT_DELIVERY);
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("ยังไม่ยืนยัน (pending) → เริ่มส่งไม่ได้")
    void notReady_rejected() {
        order("pending", "delivery");
        assertThat(service.start(7L).outcome()).isEqualTo(DeliveryService.Outcome.NOT_READY);
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("OrderService ไม่ยอม (ยังไม่จ่าย) → PAYMENT_REQUIRED ไม่สร้างการติดตาม")
    void unpaid_blockedByOrderService() {
        order("confirmed", "delivery");
        when(orderService.updateDeliveryStatus(7L, "shipping")).thenReturn(OrderService.UpdateStatusResult.PAYMENT_REQUIRED);

        assertThat(service.start(7L).outcome()).isEqualTo(DeliveryService.Outcome.PAYMENT_REQUIRED);
        verify(tracking, never()).save(any());
    }

    @Test
    @DisplayName("เริ่มส่ง: สถานะเป็น shipping ผ่าน OrderService + ออกจากสาขาที่รับผิดชอบ order แม้ไม่ใช่สาขาที่ใกล้ที่สุด")
    void start_fromOrderBranch() {
        order("preparing", "delivery").setBranchId(2L);
        stubStart();
        when(branches.findById(2L)).thenReturn(Optional.of(branch(2, 12.93, 100.88)));

        DeliveryService.Result r = service.start(7L);

        assertThat(r.outcome()).isEqualTo(DeliveryService.Outcome.OK);
        assertThat(savedTracking().getOriginBranchId()).isEqualTo(2L);
        assertThat(r.view().orderStatus()).isEqualTo("shipping");
        verify(branches, never()).nearestTo(any());
        verify(orders, never()).assignBranch(anyLong(), anyLong());
    }

    @Test
    @DisplayName("order เก่าที่ไม่ระบุสาขา → ออกจากสาขาที่ใกล้ที่สุด และบันทึกสาขาไว้กับ order")
    void start_legacyOrder_nearestBranchRecorded() {
        order("preparing", "delivery");
        stubStart();
        when(branches.nearestTo(home)).thenReturn(Optional.of(branch(1, 13.76, 100.50)));

        service.start(7L);

        assertThat(savedTracking().getOriginBranchId()).isEqualTo(1L);
        verify(orders).assignBranch(7L, 1L);
    }

    @Test
    @DisplayName("งานจัดส่ง: เห็นเฉพาะสาขาที่ขอ")
    void jobs_filteredByBranch() {
        OrderEntity mine = order("preparing", "delivery");
        mine.setBranchId(1L);
        OrderEntity other = order("preparing", "delivery");
        other.setBranchId(2L);
        when(orders.findByOrderTypeAndPaymentStatusAndOrderStatusInOrderByCreatedAtAsc(any(), any(), any()))
                .thenReturn(List.of(mine, other));
        when(branches.names()).thenReturn(Map.of(1L, "สาขาสยาม"));

        assertThat(service.jobs(OrderBranchFilter.only(1L))).singleElement()
                .satisfies(v -> assertThat(v.branchName()).isEqualTo("สาขาสยาม"));
        assertThat(service.jobs(OrderBranchFilter.ALL)).hasSize(2);
    }

    private void stubStart() {
        when(orderService.updateDeliveryStatus(7L, "shipping")).thenReturn(OrderService.UpdateStatusResult.SUCCESS);
        when(tracking.findById(7L)).thenReturn(Optional.empty());
        when(planner.plan(any(), any())).thenReturn(new RoutePlanner.Plan(
                List.of(new GeoPoint(13.76, 100.50), home), RoutePlanner.Source.STRAIGHT, 1100,
                Optional.empty()));
        when(tracking.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private DeliveryTrackingEntity savedTracking() {
        ArgumentCaptor<DeliveryTrackingEntity> saved = ArgumentCaptor.forClass(DeliveryTrackingEntity.class);
        verify(tracking).save(saved.capture());
        return saved.getValue();
    }

    @Test
    @DisplayName("ส่งตำแหน่งตอนยังไม่ได้เริ่มส่ง → ปฏิเสธ")
    void location_notShipping() {
        order("preparing", "delivery");
        assertThat(service.updateLocation(7L, home).outcome()).isEqualTo(DeliveryService.Outcome.NOT_SHIPPING);
    }

    @Test
    @DisplayName("ตำแหน่งนอกประเทศไทย/ไม่มีค่า → ปฏิเสธโดยไม่ค้นฐานข้อมูล")
    void location_invalid() {
        assertThat(service.updateLocation(7L, new GeoPoint(0, 0)).outcome())
                .isEqualTo(DeliveryService.Outcome.INVALID_LOCATION);
        assertThat(service.updateLocation(7L, null).outcome()).isEqualTo(DeliveryService.Outcome.INVALID_LOCATION);
        verify(orders, never()).findById(anyLong());
    }

    private final GeoPoint shop = new GeoPoint(13.76, 100.50);

    private DeliveryTrackingEntity shippingFromShop() {
        order("shipping", "delivery");
        DeliveryTrackingEntity t = new DeliveryTrackingEntity(7L, 1L, shop, java.time.LocalDateTime.now());
        t.moveRider(new GeoPoint(13.758, 100.50), java.time.LocalDateTime.now());
        when(tracking.findById(7L)).thenReturn(Optional.of(t));
        return t;
    }

    @Test
    @DisplayName("A* จากเครื่องไรเดอร์: เก็บเส้น + คิดระยะเองที่ server และไม่ทับตำแหน่งไรเดอร์")
    void saveAstar() {
        DeliveryTrackingEntity t = shippingFromShop();
        when(tracking.save(any())).thenAnswer(inv -> inv.getArgument(0));
        List<GeoPoint> path = List.of(shop, new GeoPoint(13.76, 100.501), new GeoPoint(13.75, 100.501), home);

        DeliveryService.Result r = service.saveAstar(7L, path, 321);

        assertThat(r.outcome()).isEqualTo(DeliveryService.Outcome.OK);
        assertThat(r.view().routeSource()).isEqualTo("astar");
        assertThat(r.view().route()).isEqualTo(path);
        assertThat(t.getAstarNodes()).isEqualTo(321);
        assertThat(t.getRouteDistanceM()).isEqualTo(RouteProgress.length(path));
        assertThat(t.getAstarDistanceM()).isBetween(1_100.0, 1_120.0).isLessThan(t.getRouteDistanceM());
        assertThat(t.rider()).isNotNull();
    }

    @Test
    @DisplayName("ไรเดอร์ออกนอกเส้นทาง: เส้นใหม่เริ่มที่ไรเดอร์ แทนเส้นเดิม แต่ผลเทียบครั้งแรกคงเดิม")
    void saveAstar_reroute() {
        DeliveryTrackingEntity t = shippingFromShop();
        when(tracking.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service.saveAstar(7L, List.of(shop, new GeoPoint(13.755, 100.50), home), 321);
        Double planned = t.getRouteDistanceM();
        GeoPoint rider = new GeoPoint(13.756, 100.51);
        t.moveRider(rider, java.time.LocalDateTime.now());
        List<GeoPoint> fresh = List.of(rider, new GeoPoint(13.75, 100.51), home);

        DeliveryService.Result r = service.saveAstar(7L, fresh, 50);

        assertThat(r.view().route()).isEqualTo(fresh);
        assertThat(t.getAstarNodes()).isEqualTo(321);
        assertThat(t.getRouteDistanceM()).isEqualTo(planned);
        assertThat(r.view().remainingMeters()).isEqualTo(RouteProgress.length(fresh));
    }

    @Test
    @DisplayName("เวลาถึงคิดจากความเร็วเฉลี่ยของการส่งจริง และบอกหน้าเว็บด้วยว่าใช้ความเร็วเท่าไร")
    void eta_usesMeasuredSpeed() {
        shippingFromShop();
        when(tracking.save(any())).thenAnswer(inv -> inv.getArgument(0));
        java.time.LocalDateTime start = java.time.LocalDateTime.now().minusDays(1);
        when(tracking.findTripsCompletedSince(any())).thenReturn(java.util.Collections.nCopies(5,
                new com.app.my_project.common.DeliveredTrip(10_000.0, start, start.plusMinutes(30)))); // 20 กม./ชม.

        var view = service.saveAstar(7L, List.of(shop, new GeoPoint(13.755, 100.50), home), 321).view();

        assertThat(view.speedMeasured()).isTrue();
        assertThat(view.speedMps()).isEqualTo(10_000.0 / 1_800);
        assertThat(view.etaSeconds()).isEqualTo(view.remainingMeters() / view.speedMps());
    }

    @Test
    @DisplayName("A* จากเครื่องไรเดอร์: ไม่ใช่เส้นจากร้านถึงบ้านของ order นี้ → ไม่เก็บ")
    void saveAstar_wrongEnds() {
        shippingFromShop();
        GeoPoint middle = new GeoPoint(13.755, 100.50);
        GeoPoint elsewhere = new GeoPoint(13.90, 100.60);

        for (List<GeoPoint> bad : List.of(List.<GeoPoint>of(), List.of(shop, home), List.of(shop, middle, elsewhere),
                List.of(elsewhere, middle, home), List.of(shop, new GeoPoint(0, 0), home)))
            assertThat(service.saveAstar(7L, bad, 10).outcome()).isEqualTo(DeliveryService.Outcome.INVALID_ROUTE);
        assertThat(service.saveAstar(7L, List.of(shop, middle, home), 0).outcome())
                .isEqualTo(DeliveryService.Outcome.INVALID_ROUTE);
        verify(tracking, never()).save(any());
    }

    @Test
    @DisplayName("A* ของ order ที่ไม่ได้กำลังส่ง → ไม่เก็บ")
    void saveAstar_notShipping() {
        order("delivered", "delivery");
        assertThat(service.saveAstar(7L, List.of(shop, home, home), 5).outcome())
                .isEqualTo(DeliveryService.Outcome.NOT_SHIPPING);
        verify(tracking, never()).save(any());
    }

    @Test
    @DisplayName("ส่งสำเร็จ: เปลี่ยนเป็น delivered ผ่าน OrderService")
    void complete() {
        order("shipping", "delivery");
        when(orderService.updateDeliveryStatus(7L, "delivered")).thenReturn(OrderService.UpdateStatusResult.SUCCESS);
        when(tracking.findById(7L)).thenReturn(Optional.empty());

        assertThat(service.complete(7L).outcome()).isEqualTo(DeliveryService.Outcome.OK);
        verify(orderService).updateDeliveryStatus(7L, "delivered");
    }

    @Test
    @DisplayName("เส้นทางเก็บ/อ่านกลับเป็น JSON ได้ตรงเดิม")
    void routeJson_roundTrip() {
        List<GeoPoint> path = List.of(home, new GeoPoint(13.76, 100.51));
        assertThat(DeliveryService.fromJson(DeliveryService.toJson(path))).isEqualTo(path);
    }
}
