package com.app.my_project.service;

import com.app.my_project.common.NotificationEvent;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.TableReservationEntity;
import com.app.my_project.service.NotificationRules.OrderState;
import com.app.my_project.service.NotificationRules.Stage;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostUpdate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * ดูการเปลี่ยนสถานะของ order / การจอง / รอบทานที่ร้าน แล้วส่ง {@link NotificationEvent} ออกไป
 *
 * ═══ ทำไมใช้ JPA listener แทนการเรียกในแต่ละ service ═══
 * สถานะถูกเปลี่ยนจากหลายที่ (ชำระเงิน, คำขอยกเลิก, แอดมิน, webhook Stripe) — ถ้าไปแทรกโค้ดแจ้งเตือนทุกที่
 * ต้องแก้ตรรกะการจ่ายเงินซึ่งห้ามแตะ (BUSINESS_RULES.md ข้อ 3) และลืมง่ายเมื่อเพิ่มทางใหม่
 * listener เห็นทุกการบันทึกลงฐานข้อมูลโดยไม่ต้องแก้โค้ดเดิม
 *
 * สถานะก่อนหน้าจำไว้ตอนโหลดแถว (@PostLoad) ใน WeakHashMap ตามตัว object — แถวที่เลิกใช้ถูกเก็บกวาดเอง
 * Hibernate สร้าง listener เองด้วย constructor เปล่า จึงรับ publisher ผ่าน {@link PublisherBinding} ตอนแอปเริ่ม
 */
public class StatusChangeListener {

    private static final Map<Object, Object> PREVIOUS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Consumer<NotificationEvent> publish = event -> { };

    /** ให้ Spring ส่งตัวกระจาย event มาให้ — คลาสนี้ไม่ได้ถูกสร้างโดย Spring */
    @Component
    static class PublisherBinding {
        PublisherBinding(ApplicationEventPublisher publisher) {
            publish = publisher::publishEvent;
        }
    }

    /** สำหรับ test เท่านั้น */
    static void publishTo(Consumer<NotificationEvent> consumer) {
        publish = consumer;
    }

    @PostLoad
    public void remember(Object entity) {
        PREVIOUS.put(entity, stateOf(entity));
    }

    @PostPersist
    @PostUpdate
    public void detect(Object entity) {
        Object after = stateOf(entity);
        Object before = PREVIOUS.put(entity, after);
        eventsFor(entity, before, after).forEach(publish);
    }

    private static Object stateOf(Object entity) {
        return switch (entity) {
            case OrderEntity o -> new OrderState(o.getOrderStatus(), o.getPaymentStatus());
            case TableReservationEntity r -> String.valueOf(r.getStatus());
            case DineInOrderEntity d -> String.valueOf(d.getOrderStatus());
            default -> null;
        };
    }

    private static List<NotificationEvent> eventsFor(Object entity, Object before, Object after) {
        return switch (entity) {
            case OrderEntity o -> NotificationRules
                    .forOrder(o.getOrderType(), (OrderState) before, (OrderState) after).stream()
                    .map(s -> event(o.getEmail(), s, o.getId(), o.getOrdCode(), o.getFulfillment()))
                    .toList();
            case TableReservationEntity r -> NotificationRules
                    .forReservation((String) before, (String) after).stream()
                    .map(s -> event(r.getEmail(), s, r.getId(), r.getReservationCode(), r.getTableNo()))
                    .toList();
            case DineInOrderEntity d -> NotificationRules
                    .forDineInRound((String) before, (String) after).stream()
                    .map(s -> event(d.getEmail(), s, d.getId(), d.getOrdCode(), d.getTableNo()))
                    .toList();
            default -> List.of();
        };
    }

    private static NotificationEvent event(String email, Stage stage, Long id, String code, String detail) {
        return new NotificationEvent(email, stage.kind(), stage.name(), id, code, detail);
    }
}
