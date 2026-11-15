package com.app.my_project.service;

import com.app.my_project.common.OrderCodeGenerator;
import com.app.my_project.entity.OrderCodeReservationEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.repository.OrderCodeReservationRepository;
import com.app.my_project.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * เลข order ของลูกค้า (ออนไลน์ / บิลทานในร้าน)
 *
 * ═══ กติกา (BUSINESS_RULES.md) ═══
 * เลข order เปลี่ยนก็ต่อเมื่อการสั่งซื้อสำเร็จแล้วเท่านั้น
 *  - กดจ่ายใหม่ / สลับวิธีจ่าย ขณะแถวเดิมยังอยู่ → เขียนทับแถวเดิม เลขเดิม (PaymentStateService.prepareForNewIntent)
 *  - ยกเลิก / QR หมดอายุ / ไม่แจ้งโอนในเวลา → แถวถูกลบ แต่เลขถูกจองไว้ที่นี่ (remember)
 *    รอบถัดไปของลูกค้าคนเดิมในช่องทางเดิมได้เลขนี้กลับไป (codeForNewOrder)
 *  - จ่ายสำเร็จ → ล้างการจอง (forget) order ถัดไปได้เลขใหม่
 *
 * order ที่แอดมินสร้างเอง (POS หน้าร้าน) ไม่ผ่านกติกานี้ — ได้เลขใหม่ทุกครั้งเหมือนเดิม
 */
@Service
public class OrderCodeService {

    private static final Logger log = LoggerFactory.getLogger(OrderCodeService.class);

    /** ช่องทางที่ลูกค้าจ่ายเอง — มีการจองเลข */
    static final Set<String> SELF_SERVE_TYPES = Set.of("online", "dine-in");

    private final OrderCodeReservationRepository reservationRepository;
    private final OrderRepository orderRepository;
    private final OrderCodeGenerator codeGenerator;

    public OrderCodeService(OrderCodeReservationRepository reservationRepository,
            OrderRepository orderRepository,
            OrderCodeGenerator codeGenerator) {
        this.reservationRepository = reservationRepository;
        this.orderRepository = orderRepository;
        this.codeGenerator = codeGenerator;
    }

    /**
     * order ที่ยังไม่สำเร็จกำลังจะถูกลบ — จองเลขของมันไว้ให้รอบถัดไปของลูกค้าคนเดิม
     *
     * จองทับของเดิมได้ (ลูกค้าหนึ่งคนจองได้หนึ่งเลขต่อช่องทาง)
     */
    @Transactional
    public void remember(OrderEntity order) {
        if (order.getEmail() == null || order.getOrdCode() == null || order.getOrdCode().isBlank()
                || !SELF_SERVE_TYPES.contains(order.getOrderType()))
            return;
        String key = OrderCodeReservationEntity.keyOf(order.getEmail(), order.getOrderType());
        OrderCodeReservationEntity r = reservationRepository.findById(key).orElseGet(OrderCodeReservationEntity::new);
        r.setKey(key);
        r.setEmail(order.getEmail());
        r.setOrderType(order.getOrderType());
        r.setOrdCode(order.getOrdCode());
        r.setReservedAt(LocalDateTime.now());
        reservationRepository.save(r);
        log.info("จองเลข {} ไว้ให้ {} ({}) — ยังสั่งซื้อไม่สำเร็จ", order.getOrdCode(), order.getEmail(), order.getOrderType());
    }

    /** สั่งซื้อสำเร็จแล้ว — order ถัดไปของลูกค้าต้องได้เลขใหม่ */
    @Transactional
    public void forget(String email, String orderType) {
        if (email == null || orderType == null)
            return;
        reservationRepository.deleteById(OrderCodeReservationEntity.keyOf(email, orderType));
    }

    /**
     * เลขของ order ใหม่ที่เพิ่งสร้าง (id ใหม่) — ใช้เลขที่จองไว้ถ้ามี ไม่งั้นออกเลขจาก id
     *
     * เลขที่จองไว้แต่ถูกใช้อยู่แล้ว (ไม่ควรเกิด) หรือถูกคำขออื่นหยิบไปก่อน → ออกเลขใหม่
     */
    @Transactional
    public String codeForNewOrder(String email, String orderType, Long orderId) {
        if (email != null && SELF_SERVE_TYPES.contains(orderType)) {
            String key = OrderCodeReservationEntity.keyOf(email, orderType);
            var reserved = reservationRepository.findById(key);
            if (reserved.isPresent()) {
                String code = reserved.get().getOrdCode();
                boolean claimed = reservationRepository.claim(key, code) == 1;
                boolean free = orderRepository.findByOrdCode(code).isEmpty();
                if (claimed && free) {
                    log.info("ใช้เลขเดิม {} กับ order {} ของ {}", code, orderId, email);
                    return code;
                }
            }
        }
        return codeGenerator.generate(orderId);
    }
}
