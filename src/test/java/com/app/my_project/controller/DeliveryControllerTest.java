package com.app.my_project.controller;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.common.GeoPoint;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.service.DeliveryService;
import com.app.my_project.service.OrderBranchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ลูกค้าเห็นการจัดส่งเฉพาะของตัวเอง · งานไรเดอร์เป็นของแอดมินเท่านั้น */
@ExtendWith(MockitoExtension.class)
class DeliveryControllerTest {

    @Mock private DeliveryService delivery;
    @Mock private CurrentUser currentUser;
    @Mock private OrderBranchService orderBranches;

    private DeliveryController controller;

    @BeforeEach
    void setUp() {
        controller = new DeliveryController(delivery, currentUser, orderBranches);
    }

    @Test
    @DisplayName("order ของคนอื่น → 404 (ไม่บอกว่ามีเลขนี้อยู่)")
    void track_notOwner_404() {
        OrderEntity o = new OrderEntity();
        o.setEmail("owner@example.com");
        when(delivery.findByOrdCode("ORD1")).thenReturn(Optional.of(o));
        when(currentUser.isAdminOrOwner("Bearer other", "owner@example.com")).thenReturn(false);

        assertThat(controller.track("Bearer other", "ORD1").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(delivery, never()).track(any());
    }

    @Test
    @DisplayName("ไม่ใช่แอดมิน → สั่งเริ่มส่ง/ส่งตำแหน่ง/ส่งสำเร็จไม่ได้")
    void riderEndpoints_adminOnly() {
        when(currentUser.isAdmin(any())).thenReturn(false);

        assertThat(controller.start("Bearer customer", 7L).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.location("Bearer customer", 7L, Map.of("lat", 13.7, "lng", 100.5)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.route("Bearer customer", 7L, new DeliveryController.AstarRoute(List.of(), 1)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.complete("Bearer customer", 7L).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(delivery);
    }

    @Test
    @DisplayName("เส้นทาง A*: แปลงเป็นพิกัด · จุดผิดรูปแม้จุดเดียว = ใช้ทั้งเส้นไม่ได้")
    void astarRoute_points() {
        assertThat(new DeliveryController.AstarRoute(List.of(new double[] { 13.7, 100.5 }), 1).points())
                .containsExactly(new GeoPoint(13.7, 100.5));
        assertThat(new DeliveryController.AstarRoute(List.of(new double[] { 13.7, 100.5 }, new double[] { 1 }), 1).points())
                .isEmpty();
        assertThat(new DeliveryController.AstarRoute(null, 1).points()).isEmpty();
    }

    @Test
    @DisplayName("งานของสาขาอื่น → 403 ไม่แตะการจัดส่ง")
    void riderEndpoints_otherBranch_forbidden() {
        when(currentUser.isAdmin("Bearer rider")).thenReturn(true);
        when(orderBranches.isOtherBranch("Bearer rider", 7L)).thenReturn(true);

        assertThat(controller.start("Bearer rider", 7L).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(controller.complete("Bearer rider", 7L).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(delivery);
    }
}
