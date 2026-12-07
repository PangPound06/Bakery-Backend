package com.app.my_project.service;

import com.app.my_project.common.NotificationEvent;
import com.app.my_project.common.NotificationKind;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.TableReservationEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** listener จำสถานะตอนโหลด แล้วส่ง event เมื่อบันทึกด้วยสถานะใหม่ — ข้อมูลอ้างอิงมาจากแถวจริง */
class StatusChangeListenerTest {

    private final StatusChangeListener listener = new StatusChangeListener();
    private final List<NotificationEvent> published = new ArrayList<>();

    @BeforeEach
    void capture() {
        StatusChangeListener.publishTo(published::add);
    }

    @AfterEach
    void reset() {
        StatusChangeListener.publishTo(e -> { });
    }

    @Test
    @DisplayName("order ออนไลน์: โหลด → แอดมินเปลี่ยนเป็นกำลังจัดส่ง → แจ้ง shipping พร้อมเลข order และวิธีรับ")
    void orderShipping() {
        OrderEntity o = new OrderEntity();
        o.setEmail("Me@Example.com");
        o.setOrderType("online");
        o.setOrdCode("ORD1");
        o.setFulfillment("pickup");
        o.setPaymentStatus("paid");
        o.setOrderStatus("preparing");
        listener.remember(o);

        o.setOrderStatus("shipping");
        listener.detect(o);

        assertThat(published).containsExactly(
                new NotificationEvent("Me@Example.com", NotificationKind.ORDER, "shipping", null, "ORD1", "pickup"));
    }

    @Test
    @DisplayName("บันทึกครั้งที่สองโดยสถานะไม่เปลี่ยน ไม่แจ้งซ้ำ")
    void secondFlushSameStatus_silent() {
        OrderEntity o = new OrderEntity();
        o.setOrderType("online");
        o.setPaymentStatus("paid");
        o.setOrderStatus("confirmed");
        listener.remember(o);
        o.setOrderStatus("preparing");
        listener.detect(o);
        listener.detect(o);

        assertThat(published).hasSize(1);
    }

    @Test
    @DisplayName("จองโต๊ะใหม่ → requested พร้อมเลขจอง")
    void newReservation() {
        TableReservationEntity r = new TableReservationEntity();
        r.setEmail("me@example.com");
        r.setStatus("pending");
        r.setReservationCode("RSV1");
        listener.detect(r);

        assertThat(published).extracting(NotificationEvent::stage, NotificationEvent::refCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("requested", "RSV1"));
    }

    @Test
    @DisplayName("รอบทานที่ร้าน: กำลังทำ → พร้อมเสิร์ฟ พร้อมเลขโต๊ะ")
    void dineInReady() {
        DineInOrderEntity d = new DineInOrderEntity();
        d.setEmail("me@example.com");
        d.setTableNo("12");
        d.setOrderStatus("preparing");
        listener.remember(d);
        d.setOrderStatus("ready");
        listener.detect(d);

        assertThat(published).extracting(NotificationEvent::stage, NotificationEvent::detail)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("ready", "12"));
    }
}
