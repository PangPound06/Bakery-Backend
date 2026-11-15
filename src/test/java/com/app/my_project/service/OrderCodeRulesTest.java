package com.app.my_project.service;

import com.app.my_project.common.OrderCodeGenerator;
import com.app.my_project.entity.OrderCodeReservationEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.repository.OrderCodeReservationRepository;
import com.app.my_project.repository.OrderItemRepository;
import com.app.my_project.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * กติกาเลข order (BUSINESS_RULES.md ข้อ 1) — "เลข order เปลี่ยนก็ต่อเมื่อการสั่งซื้อสำเร็จแล้วเท่านั้น"
 *
 * ทุก test ในไฟล์นี้คือข้อ "ทำได้ / ทำไม่ได้" ในไฟล์กฎ ถ้า test ใดพัง แปลว่ามีการแก้ที่ผิดกติกา
 * ที่เก็บเลขที่จองไว้เป็น Map ในหน่วยความจำ (แทนตาราง tb_order_code_reservation)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("กติกาเลข order — เปลี่ยนเมื่อสั่งซื้อสำเร็จเท่านั้น")
class OrderCodeRulesTest {

    private static final String ALICE = "alice@example.com";
    private static final String BOB = "bob@example.com";

    @Mock private OrderCodeReservationRepository reservationRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private StockService stockService;
    @Mock private CartService cartService;
    @Mock private JdbcTemplate jdbcTemplate;

    private final OrderCodeGenerator generator = new OrderCodeGenerator();
    /** ตาราง tb_order_code_reservation จำลอง */
    private final Map<String, OrderCodeReservationEntity> reservations = new HashMap<>();
    /** ตาราง tb_orders จำลอง (เฉพาะ ordCode ที่ยังมีแถวอยู่) */
    private final Map<String, OrderEntity> ordersByCode = new HashMap<>();

    private OrderCodeService codes;
    private PaymentStateService payments;
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        when(reservationRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(reservations.get(inv.<String>getArgument(0))));
        when(reservationRepository.save(any())).thenAnswer(inv -> {
            OrderCodeReservationEntity r = inv.getArgument(0);
            reservations.put(r.getKey(), r);
            return r;
        });
        doAnswer(inv -> reservations.remove(inv.<String>getArgument(0))).when(reservationRepository).deleteById(anyString());
        when(reservationRepository.claim(anyString(), anyString())).thenAnswer(inv -> {
            OrderCodeReservationEntity r = reservations.get(inv.<String>getArgument(0));
            if (r == null || !r.getOrdCode().equals(inv.getArgument(1)))
                return 0;
            reservations.remove(r.getKey());
            return 1;
        });
        when(orderRepository.findByOrdCode(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(ordersByCode.get(inv.<String>getArgument(0))));
        when(orderRepository.findById(any()))
                .thenAnswer(inv -> ordersByCode.values().stream().filter(o -> o.getId().equals(inv.getArgument(0))).findFirst());
        doAnswer(inv -> ordersByCode.remove(inv.<OrderEntity>getArgument(0).getOrdCode())).when(orderRepository).delete(any(OrderEntity.class));

        codes = new OrderCodeService(reservationRepository, orderRepository, generator);
        payments = new PaymentStateService(orderRepository, orderItemRepository, stockService, cartService, jdbcTemplate, codes);
    }

    // ─── ตัวช่วยจำลองเหตุการณ์ ───

    /** ลูกค้ากดจ่ายเงิน แล้วระบบต้องสร้างแถว order ใหม่ (id ใหม่ทุกครั้ง) */
    private OrderEntity startPayment(String email, String type) {
        OrderEntity o = new OrderEntity();
        o.setId(nextId++);
        o.setEmail(email);
        o.setOrderType(type);
        o.setPaymentStatus(PaymentStateService.AWAITING);
        o.setOrdCode(codes.codeForNewOrder(email, type, o.getId()));
        ordersByCode.put(o.getOrdCode(), o);
        return o;
    }

    /** ลูกค้ากดยกเลิก / QR หมดอายุ / ไม่แจ้งโอนในเวลา → แถวถูกลบ */
    private void abandon(OrderEntity o) {
        assertThat(payments.discardUnpaid(o.getId(), "ทดสอบ")).isTrue();
    }

    /** Stripe ยืนยันว่าได้เงิน */
    private void pay(OrderEntity o) {
        payments.markPaid(o.getId(), "pi_test_" + o.getId());
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("✅ ทำได้ / ต้องเป็นแบบนี้")
    class Allowed {

        @Test
        @DisplayName("สั่งครั้งแรก → ได้เลขใหม่จาก id ของแถว")
        void firstOrder_getsGeneratedCode() {
            OrderEntity o = startPayment(ALICE, "online");
            assertThat(o.getOrdCode()).isEqualTo(generator.generate(o.getId()));
        }

        @Test
        @DisplayName("กดยกเลิกการชำระเงินแล้วจ่ายใหม่ → เลข order เดิม (แม้แถวใหม่ id ใหม่)")
        void cancelThenRetry_keepsCode() {
            OrderEntity first = startPayment(ALICE, "online");
            abandon(first);

            OrderEntity retry = startPayment(ALICE, "online");

            assertThat(retry.getId()).isNotEqualTo(first.getId());
            assertThat(retry.getOrdCode()).isEqualTo(first.getOrdCode());
        }

        @Test
        @DisplayName("ยกเลิก/หมดเวลาหลายรอบติดกัน → เลขเดิมทุกรอบ")
        void manyAbandons_keepCode() {
            OrderEntity first = startPayment(ALICE, "online");
            String code = first.getOrdCode();
            abandon(first);
            for (int i = 0; i < 3; i++) {
                OrderEntity again = startPayment(ALICE, "online");
                assertThat(again.getOrdCode()).isEqualTo(code);
                abandon(again);
            }
            assertThat(startPayment(ALICE, "online").getOrdCode()).isEqualTo(code);
        }

        @Test
        @DisplayName("จ่ายสำเร็จแล้ว → order ถัดไปได้เลขใหม่")
        void afterSuccess_nextOrderGetsNewCode() {
            OrderEntity paid = startPayment(ALICE, "online");
            pay(paid);

            OrderEntity next = startPayment(ALICE, "online");

            assertThat(next.getOrdCode()).isNotEqualTo(paid.getOrdCode());
            assertThat(next.getOrdCode()).isEqualTo(generator.generate(next.getId()));
        }

        @Test
        @DisplayName("ยกเลิก → จ่ายใหม่ด้วยเลขเดิม → สำเร็จ → order ถัดไปได้เลขใหม่")
        void abandonRetryPay_thenNewCode() {
            OrderEntity first = startPayment(ALICE, "online");
            abandon(first);
            OrderEntity retry = startPayment(ALICE, "online");
            pay(retry);

            OrderEntity next = startPayment(ALICE, "online");

            assertThat(retry.getOrdCode()).isEqualTo(first.getOrdCode());
            assertThat(next.getOrdCode()).isNotEqualTo(first.getOrdCode());
        }

        @Test
        @DisplayName("บิลทานในร้านใช้กติกาเดียวกัน (แยกจากออนไลน์)")
        void dineInBill_followsSameRule() {
            OrderEntity bill = startPayment(ALICE, "dine-in");
            abandon(bill);
            assertThat(startPayment(ALICE, "dine-in").getOrdCode()).isEqualTo(bill.getOrdCode());
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("⛔ ทำไม่ได้ / ห้ามเกิด")
    class NotAllowed {

        @Test
        @DisplayName("ห้ามได้เลขใหม่ทุกครั้งที่กดจ่ายใหม่ ทั้งที่ยังไม่สำเร็จ")
        void retryMustNotChangeCode() {
            OrderEntity first = startPayment(ALICE, "online");
            abandon(first);
            assertThat(startPayment(ALICE, "online").getOrdCode()).isEqualTo(first.getOrdCode());
        }

        @Test
        @DisplayName("ห้ามใช้เลขเดิมซ้ำหลังสั่งซื้อสำเร็จ")
        void paidCodeIsNeverReused() {
            OrderEntity paid = startPayment(ALICE, "online");
            pay(paid);
            for (int i = 0; i < 3; i++) {
                OrderEntity o = startPayment(ALICE, "online");
                assertThat(o.getOrdCode()).isNotEqualTo(paid.getOrdCode());
                abandon(o);
            }
        }

        @Test
        @DisplayName("ห้ามลูกค้าคนอื่นได้เลขที่จองไว้ของเรา")
        void otherCustomerNeverGetsMyCode() {
            OrderEntity mine = startPayment(ALICE, "online");
            abandon(mine);

            assertThat(startPayment(BOB, "online").getOrdCode()).isNotEqualTo(mine.getOrdCode());
            assertThat(startPayment(ALICE, "online").getOrdCode()).isEqualTo(mine.getOrdCode());
        }

        @Test
        @DisplayName("ห้ามเลขข้ามช่องทาง (ออนไลน์ ↔ บิลทานในร้าน)")
        void codesDoNotCrossChannels() {
            OrderEntity online = startPayment(ALICE, "online");
            abandon(online);

            assertThat(startPayment(ALICE, "dine-in").getOrdCode()).isNotEqualTo(online.getOrdCode());
        }

        @Test
        @DisplayName("ห้ามเลขซ้ำกับ order ที่ยังมีอยู่ — เลขที่จองไว้ถูกใช้แล้วให้ออกเลขใหม่")
        void reservedCodeAlreadyInUse_generatesNew() {
            OrderEntity first = startPayment(ALICE, "online");
            abandon(first);
            OrderEntity squatter = new OrderEntity();
            squatter.setId(999L);
            squatter.setOrdCode(first.getOrdCode());
            ordersByCode.put(first.getOrdCode(), squatter);

            OrderEntity retry = startPayment(ALICE, "online");

            assertThat(retry.getOrdCode()).isEqualTo(generator.generate(retry.getId()));
        }

        @Test
        @DisplayName("ห้ามสองคำขอพร้อมกันได้เลขเดียวกัน — คำขอที่หยิบไม่ทันได้เลขใหม่")
        void concurrentClaim_onlyOneWins() {
            OrderEntity first = startPayment(ALICE, "online");
            abandon(first);
            when(reservationRepository.claim(anyString(), anyString())).thenReturn(0);

            assertThat(startPayment(ALICE, "online").getOrdCode()).isNotEqualTo(first.getOrdCode());
        }

        @Test
        @DisplayName("order ที่แอดมินสร้างเอง (POS) ไม่จองเลข และไม่ใช้เลขที่จองไว้")
        void posOrdersAreOutsideTheRule() {
            OrderEntity pos = new OrderEntity();
            pos.setEmail(ALICE);
            pos.setOrderType("pos");
            pos.setOrdCode("ORD-POS");
            codes.remember(pos);
            assertThat(reservations).isEmpty();

            OrderEntity online = startPayment(ALICE, "online");
            abandon(online);
            assertThat(codes.codeForNewOrder(ALICE, "pos", 555L)).isEqualTo(generator.generate(555L));
        }

        @Test
        @DisplayName("แจ้งโอนแล้ว (รอร้านตรวจ) ห้ามลบ จึงไม่จองเลขซ้ำซ้อน")
        void verifyingTransferIsNotDiscarded() {
            OrderEntity o = startPayment(ALICE, "online");
            o.setPaymentStatus(PaymentStateService.VERIFYING);

            assertThat(payments.discardUnpaid(o.getId(), "ทดสอบ")).isFalse();
            assertThat(reservations).isEmpty();
        }
    }
}
