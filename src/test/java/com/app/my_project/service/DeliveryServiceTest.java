package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** กติกาการจัดส่ง: เฉพาะ order จัดส่งที่พร้อมส่ง · เปลี่ยนสถานะผ่าน OrderService · ออกจากสาขาที่ใกล้ลูกค้าที่สุด */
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
        service = new DeliveryService(orders, orderService, branches, tracking, planner);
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
        when(orders.findById(7L)).thenReturn(Optional.of(o));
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
    @DisplayName("เริ่มส่ง: สถานะเป็น shipping ผ่าน OrderService + ออกจากสาขาที่ใกล้ลูกค้าที่สุด")
    void start_nearestBranch() {
        order("preparing", "delivery");
        when(orderService.updateDeliveryStatus(7L, "shipping")).thenReturn(OrderService.UpdateStatusResult.SUCCESS);
        when(tracking.findById(7L)).thenReturn(Optional.empty());
        StoreBranchEntity near = branch(1, 13.76, 100.50);
        StoreBranchEntity far = branch(2, 12.93, 100.88);
        when(branches.listActive()).thenReturn(List.of(far, near));
        when(planner.plan(any(), any())).thenReturn(new RoutePlanner.Plan(
                List.of(new GeoPoint(13.76, 100.50), home), RoutePlanner.Source.STRAIGHT, 1100,
                Optional.empty(), Optional.empty()));
        when(tracking.save(any())).thenAnswer(inv -> inv.getArgument(0));

        DeliveryService.Result r = service.start(7L);

        assertThat(r.outcome()).isEqualTo(DeliveryService.Outcome.OK);
        ArgumentCaptor<DeliveryTrackingEntity> saved = ArgumentCaptor.forClass(DeliveryTrackingEntity.class);
        verify(tracking).save(saved.capture());
        assertThat(saved.getValue().getOriginBranchId()).isEqualTo(1L);
        assertThat(r.view().orderStatus()).isEqualTo("shipping");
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
