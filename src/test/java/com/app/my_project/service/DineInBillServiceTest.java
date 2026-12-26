package com.app.my_project.service;

import com.app.my_project.common.CartMode;
import com.app.my_project.common.CheckoutMethod;
import com.app.my_project.common.OrderCodeGenerator;
import com.app.my_project.common.PaymentMethods;
import com.app.my_project.common.ProductQuantityHelper;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.entity.DineInOrderItemEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.OrderItemEntity;
import com.app.my_project.repository.DineInOrderItemRepository;
import com.app.my_project.repository.DineInOrderRepository;
import com.app.my_project.repository.OrderItemRepository;
import com.app.my_project.repository.OrderCodeReservationRepository;
import com.app.my_project.repository.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DineInBillService — ราคาต้องมาจาก server และห้ามออกบิลซ้อนกับรอบที่ยังไม่จบ
 */
@ExtendWith(MockitoExtension.class)
class DineInBillServiceTest {

    private static final String EMAIL = "guest@test.com";

    @Mock private DineInOrderRepository dineInOrderRepository;
    @Mock private DineInOrderItemRepository dineInOrderItemRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private PricingService pricingService;
    @Mock private StockService stockService;
    @Mock private CartService cartService;
    @Mock private StoreBranchService branches;
    @Mock private PaymentStateService paymentStateService;
    @Mock private PaymentReconciler paymentReconciler;
    @Mock private OrderCodeReservationRepository reservationRepository;

    private static final ZoneId BANGKOK = ZoneId.of("Asia/Bangkok");
    /** เวลาปัจจุบันที่ใช้ทดสอบ — 20:00 */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 6, 20, 0);

    private static final long BRANCH = 3L;

    private DineInBillService service;

    @BeforeEach
    void setUp() {
        lenient().when(branches.isActive(BRANCH)).thenReturn(true);
        Clock fixed = Clock.fixed(NOW.atZone(BANGKOK).toInstant(), BANGKOK);
        service = new DineInBillService(dineInOrderRepository, dineInOrderItemRepository, orderRepository,
                orderItemRepository, pricingService, stockService, cartService, paymentStateService,
                paymentReconciler, new OrderCodeGenerator(),
                new OrderCodeService(reservationRepository, orderRepository, new OrderCodeGenerator()),
                new ProductQuantityHelper(), branches, fixed);
    }

    private static DineInOrderEntity buffetOrder(long id, LocalDateTime createdAt) {
        DineInOrderEntity o = tableOrder(id, "5", "completed", 0);
        o.setDineType("buffet");
        o.setCreatedAt(createdAt);
        return o;
    }

    private static DineInOrderEntity tableOrder(long id, String table, String status, double total) {
        DineInOrderEntity o = new DineInOrderEntity();
        o.setId(id);
        o.setEmail(EMAIL);
        o.setTableNo(table);
        o.setOrderStatus(status);
        o.setTotal(total);
        o.setSubtotal(total);
        o.setCreatedAt(LocalDateTime.now());
        return o;
    }

    private void echoSaves() {
        lenient().when(orderRepository.save(any())).thenAnswer(inv -> {
            OrderEntity o = inv.getArgument(0);
            if (o.getId() == null)
                o.setId(50L);
            return o;
        });
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("placeTableOrder — สั่งเข้าครัว")
    class PlaceOrder {

        @Test
        @DisplayName("ราคาจากตะกร้าทานในร้านที่ server คิด + ตัด stock เป็นชิ้น + ล้างเฉพาะตะกร้าทานในร้าน")
        void pricesFromDineInCart() {
            PricingService.PricedLine cake = new PricingService.PricedLine(
                    7L, "เค้กส้ม", "img", "cake", "1 ปอนด์ (8 ชิ้น)", 560.0, 8, 1, 560.0, "เขียนชื่อบนเค้ก");
            when(pricingService.priceCart(EMAIL, CartMode.DINE_IN, BRANCH))
                    .thenReturn(new PricingService.PricedCart(List.of(cake), 560.0, 0.0, 560.0));
            when(dineInOrderRepository.save(any())).thenAnswer(inv -> {
                DineInOrderEntity o = inv.getArgument(0);
                o.setId(3L);
                return o;
            });

            DineInOrderEntity saved = service.placeTableOrder(EMAIL, BRANCH, " 5 ", DineInBillService.DineType.ALACARTE, "  ไม่หวาน\n แยกจาน ");

            assertThat(saved.getTableNo()).isEqualTo("5");
            assertThat(saved.getDineType()).isEqualTo("alacarte");
            assertThat(saved.getNote()).isEqualTo("ไม่หวาน แยกจาน");
            assertThat(saved.getTotal()).isEqualTo(560.0);
            assertThat(saved.getOrdCode()).isEqualTo(new OrderCodeGenerator().generate(3L));
            ArgumentCaptor<DineInOrderItemEntity> item = ArgumentCaptor.forClass(DineInOrderItemEntity.class);
            verify(dineInOrderItemRepository).save(item.capture());
            assertThat(item.getValue().getQuantity()).isEqualTo(1);
            assertThat(item.getValue().getPrice()).isEqualTo(560.0);
            assertThat(item.getValue().getNote()).isEqualTo("เขียนชื่อบนเค้ก");
            verify(stockService).decreaseStock(BRANCH, 7L, 8);
            verify(cartService).clear(EMAIL, CartMode.DINE_IN);
        }

        @Test
        @DisplayName("ไม่ระบุโต๊ะ → 400 ไม่แตะตะกร้า")
        void missingTable_rejected() {
            assertThatThrownBy(() -> service.placeTableOrder(EMAIL, BRANCH, "  ", DineInBillService.DineType.ALACARTE, null))
                    .isInstanceOf(DineInBillService.BillException.class);
            verifyNoInteractions(pricingService, cartService);
        }

        @Test
        @DisplayName("ไม่เลือกสาขา / สาขาปิด → 400 ไม่แตะตะกร้า")
        void missingBranch_rejected() {
            for (Long branch : new Long[] { null, 9L }) {
                assertThatThrownBy(() -> service.placeTableOrder(EMAIL, branch, "5",
                        DineInBillService.DineType.ALACARTE, null))
                        .isInstanceOf(DineInBillService.BillException.class).hasMessageContaining("สาขา");
            }
            verifyNoInteractions(pricingService, cartService, stockService);
        }

        @Test
        @DisplayName("มีมื้อค้างที่สาขาหนึ่ง → รอบถัดไปเป็นของสาขาเดิมเสมอ แม้ส่งสาขาอื่นมา")
        void openMeal_keepsBranch() {
            DineInOrderEntity open = tableOrder(1L, "5", "completed", 100);
            open.setBranchId(8L);
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL)).thenReturn(List.of(open));
            when(pricingService.priceCart(EMAIL, CartMode.DINE_IN, 8L))
                    .thenThrow(new PricingService.CartValidationException("พอแค่นี้"));

            assertThatThrownBy(() -> service.placeTableOrder(EMAIL, BRANCH, "5",
                    DineInBillService.DineType.ALACARTE, null)).hasMessage("พอแค่นี้");
            verify(pricingService).priceCart(EMAIL, CartMode.DINE_IN, 8L);
        }

        @Test
        @DisplayName("หมายเหตุยาวเกิน 200 ตัวอักษร → 400 ไม่แตะตะกร้า")
        void noteTooLong_rejected() {
            String longNote = "ก".repeat(DineInBillService.MAX_NOTE_LENGTH + 1);

            assertThatThrownBy(() -> service.placeTableOrder(EMAIL, BRANCH, "5", DineInBillService.DineType.ALACARTE, longNote))
                    .isInstanceOf(DineInBillService.BillException.class);
            verifyNoInteractions(pricingService, cartService, stockService);
        }

        @Test
        @DisplayName("หมายเหตุว่าง / มีแต่ช่องว่าง → ไม่บันทึก (null)")
        void blankNote_isNull() {
            assertThat(DineInBillService.cleanNote("   \n ")).isNull();
            assertThat(DineInBillService.cleanNote(null)).isNull();
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("บุฟเฟต์ 100 นาที")
    class BuffetTime {

        private void cartWithOneItem() {
            PricingService.PricedLine line = new PricingService.PricedLine(
                    1L, "ชาไทย", "img", "drink", null, 45.0, 1, 1, 45.0, null);
            when(pricingService.priceCart(EMAIL, CartMode.DINE_IN, BRANCH))
                    .thenReturn(new PricingService.PricedCart(List.of(line), 45.0, 0.0, 45.0));
            when(dineInOrderRepository.save(any())).thenAnswer(inv -> {
                DineInOrderEntity o = inv.getArgument(0);
                if (o.getId() == null)
                    o.setId(9L);
                return o;
            });
        }

        @Test
        @DisplayName("ออเดอร์แรกเกิน 100 นาทีแล้ว → 409 ไม่แตะตะกร้า/stock")
        void over100Minutes_rejected() {
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(buffetOrder(1L, NOW.minusMinutes(100))));

            assertThatThrownBy(() -> service.placeTableOrder(EMAIL, BRANCH, "5", DineInBillService.DineType.BUFFET, null))
                    .isInstanceOfSatisfying(DineInBillService.BillException.class,
                            e -> assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT));
            verifyNoInteractions(pricingService, stockService, cartService);
        }

        @Test
        @DisplayName("ยังไม่ครบ 100 นาที → สั่งได้ นับจากออเดอร์แรก ไม่ใช่ออเดอร์ล่าสุด")
        void within100Minutes_allowed() {
            cartWithOneItem();
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL)).thenReturn(List.of(
                    buffetOrder(2L, NOW.minusMinutes(5)), buffetOrder(1L, NOW.minusMinutes(99))));

            DineInOrderEntity saved = service.placeTableOrder(EMAIL, BRANCH, "5", DineInBillService.DineType.BUFFET, null);

            assertThat(saved.getDineType()).isEqualTo("buffet");
            assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("ส่ง alacarte มากลางมื้อบุฟเฟต์ → ยังเป็นบุฟเฟต์และโดนจำกัดเวลา")
        void cannotSwitchToAlaCarteToDodgeLimit() {
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(buffetOrder(1L, NOW.minusMinutes(120))));

            assertThatThrownBy(() -> service.placeTableOrder(EMAIL, BRANCH, "5", DineInBillService.DineType.ALACARTE, null))
                    .isInstanceOf(DineInBillService.BillException.class);
        }

        @Test
        @DisplayName("à la carte ไม่จำกัดเวลา")
        void alaCarte_noLimit() {
            cartWithOneItem();
            DineInOrderEntity old = tableOrder(1L, "5", "completed", 50.0);
            old.setDineType("alacarte");
            old.setCreatedAt(NOW.minusHours(5));
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL)).thenReturn(List.of(old));

            assertThat(service.placeTableOrder(EMAIL, BRANCH, "5", DineInBillService.DineType.BUFFET, null).getDineType())
                    .isEqualTo("alacarte");
        }

        @Test
        @DisplayName("currentSession — สิ้นสุดเวลาสั่ง = ออเดอร์แรก + 100 นาที")
        void sessionEndsAt() {
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(buffetOrder(1L, NOW.minusMinutes(40))));

            DineInBillService.DiningSession s = service.currentSession(EMAIL, "5").orElseThrow();

            assertThat(s.orderingEndsAt()).isEqualTo(NOW.plusMinutes(60));
            assertThat(s.secondsLeftAt(NOW)).isEqualTo(60L * 60);
            assertThat(s.canOrderAt(NOW)).isTrue();
        }

        @Test
        @DisplayName("เรียกบิล → ประเภทมาจากมื้อ (บุฟเฟต์) แม้ client ส่ง alacarte")
        void bill_usesRecordedType() {
            echoSaves();
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(buffetOrder(1L, NOW.minusMinutes(30))));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 2,
                    CheckoutMethod.CARD);

            assertThat(bill.getDineType()).isEqualTo("buffet");
            assertThat(bill.getTotal()).isEqualTo(DineInBillService.BUFFET_PRICE_PER_PERSON * 2);
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("prepareBill — เรียกเก็บบิล")
    class PrepareBill {

        @Test
        @DisplayName("à la carte → ยอดรวมทุกรอบ ผูกออเดอร์ + คัดลอกรายการเป็นชิ้น")
        void alaCarte_sumsServedOrders() {
            echoSaves();
            DineInOrderEntity served = tableOrder(1L, "5", "completed", 120.0);
            DineInOrderEntity other = tableOrder(2L, "5", "completed", 80.0);
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL)).thenReturn(List.of(served, other));
            DineInOrderItemEntity item = new DineInOrderItemEntity();
            item.setProductId(7L);
            item.setQuantity(1);
            item.setPrice(120.0);
            item.setSelectedOption("1 ปอนด์ (8 ชิ้น)");
            when(dineInOrderItemRepository.findByOrderId(1L)).thenReturn(List.of(item));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.CARD);

            assertThat(bill.getTotal()).isEqualTo(200.0);
            assertThat(bill.getPaymentMethod()).isEqualTo(PaymentMethods.CARD);
            assertThat(bill.getPaymentStatus()).isEqualTo(PaymentStateService.AWAITING);
            assertThat(bill.getOrderType()).isEqualTo("dine-in");
            assertThat(served.getBillOrderId()).isEqualTo(50L);
            assertThat(other.getBillOrderId()).isEqualTo(50L);
            ArgumentCaptor<OrderItemEntity> copy = ArgumentCaptor.forClass(OrderItemEntity.class);
            verify(orderItemRepository).save(copy.capture());
            assertThat(copy.getValue().getQuantity()).isEqualTo(8);
        }

        @Test
        @DisplayName("บุฟเฟต์ → ราคาต่อคนของร้าน × จำนวนคน (ไม่รับราคาจาก client)")
        void buffet_usesServerPrice() {
            echoSaves();
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 999.0)));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.BUFFET, 3,
                    CheckoutMethod.TRANSFER);

            assertThat(bill.getTotal()).isEqualTo(DineInBillService.BUFFET_PRICE_PER_PERSON * 3);
            assertThat(bill.getBuffetPax()).isEqualTo(3);
            assertThat(bill.getPaymentMethod()).isEqualTo(PaymentMethods.PROMPTPAY_TRANSFER);
        }

        @Test
        @DisplayName("บุฟเฟต์จำนวนคนเกินโต๊ะ / ศูนย์ → 400")
        void buffet_invalidPax() {
            assertThatThrownBy(() -> service.prepareBill(EMAIL, "5", DineInBillService.DineType.BUFFET,
                    DineInBillService.MAX_BUFFET_PAX + 1, CheckoutMethod.CARD))
                    .isInstanceOf(DineInBillService.BillException.class);
            assertThatThrownBy(() -> service.prepareBill(EMAIL, "5", DineInBillService.DineType.BUFFET,
                    0, CheckoutMethod.CARD))
                    .isInstanceOf(DineInBillService.BillException.class);
            verifyNoInteractions(paymentReconciler);
        }

        @Test
        @DisplayName("แจ้งโอนบิลก่อนหน้าแล้ว รอตรวจ → 409 ไม่ออกบิลซ้อน")
        void verifyingBill_conflict() {
            OrderEntity verifying = new OrderEntity();
            verifying.setId(40L);
            verifying.setOrderType("dine-in");
            when(paymentReconciler.settleAwaiting(EMAIL, "dine-in")).thenReturn(Set.of());
            when(orderRepository.findByEmailAndPaymentStatus(EMAIL, PaymentStateService.VERIFYING))
                    .thenReturn(List.of(verifying));

            assertThatThrownBy(() -> service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.PROMPTPAY))
                    .isInstanceOfSatisfying(DineInBillService.BillException.class,
                            e -> assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT));
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("ยังไม่ได้สั่งอะไร → 400")
        void nothingOrdered() {
            assertThatThrownBy(() -> service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.PROMPTPAY))
                    .isInstanceOfSatisfying(DineInBillService.BillException.class,
                            e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        }

        @Test
        @DisplayName("ยังมีรอบที่ครัวทำไม่เสร็จ → 409 ไม่ออกบิล (กันจ่ายขาดรอบ)")
        void roundStillCooking_conflict() {
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL)).thenReturn(List.of(
                    tableOrder(1L, "5", "completed", 120.0), tableOrder(2L, "5", "preparing", 80.0)));

            assertThatThrownBy(() -> service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.CARD))
                    .isInstanceOfSatisfying(DineInBillService.BillException.class,
                            e -> assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT));
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("เรียกบิลซ้ำ → ใช้บิลรอจ่ายแถวล่าสุดต่อ แถวเกินถูกลบ")
        void reusesLatestAwaitingBill() {
            echoSaves();
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 100.0)));
            OrderEntity older = new OrderEntity();
            older.setId(10L);
            older.setOrderType("dine-in");
            OrderEntity latest = new OrderEntity();
            latest.setId(12L);
            latest.setOrderType("dine-in");
            latest.setOrdCode("ORD-KEEP");
            when(orderRepository.findByEmailAndPaymentStatus(EMAIL, PaymentStateService.VERIFYING))
                    .thenReturn(List.of());
            when(orderRepository.findByEmailAndPaymentStatus(EMAIL, PaymentStateService.AWAITING))
                    .thenReturn(List.of(older, latest));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.PROMPTPAY);

            assertThat(bill).isSameAs(latest);
            assertThat(bill.getOrdCode()).isEqualTo("ORD-KEEP");
            verify(paymentStateService).discardUnpaid(eq(10L), any());
            verify(orderItemRepository).deleteByOrderId(12L);
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("เลขบิล — เปลี่ยนเมื่อจ่ายสำเร็จเท่านั้น (BUSINESS_RULES.md ข้อ 1)")
    class BillOrderCode {

        private static final String KEY = EMAIL + "|dine-in";

        /** รอบก่อนลูกค้ายกเลิก/ไม่ได้จ่าย → เลข ORD-OLD ถูกจองไว้ให้ลูกค้าคนนี้ */
        private void reserved(String code) {
            com.app.my_project.entity.OrderCodeReservationEntity r = new com.app.my_project.entity.OrderCodeReservationEntity();
            r.setKey(KEY);
            r.setEmail(EMAIL);
            r.setOrderType("dine-in");
            r.setOrdCode(code);
            when(reservationRepository.findById(KEY)).thenReturn(java.util.Optional.of(r));
            when(reservationRepository.claim(KEY, code)).thenReturn(1);
        }

        @Test
        @DisplayName("à la carte: เรียกบิลใหม่หลังยกเลิกรอบก่อน → ได้เลขบิลเดิม")
        void alaCarte_reusesReservedCode() {
            echoSaves();
            reserved("ORD-OLD");
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 120.0)));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.PROMPTPAY);

            assertThat(bill.getOrdCode()).isEqualTo("ORD-OLD");
        }

        @Test
        @DisplayName("บุฟเฟต์: เรียกบิลใหม่หลังยกเลิกรอบก่อน → ได้เลขบิลเดิม")
        void buffet_reusesReservedCode() {
            echoSaves();
            reserved("ORD-OLD");
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 0.0)));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.BUFFET, 2,
                    CheckoutMethod.CARD);

            assertThat(bill.getOrdCode()).isEqualTo("ORD-OLD");
        }

        @Test
        @DisplayName("ไม่มีเลขค้าง (บิลแรก หรือมื้อก่อนจ่ายสำเร็จแล้ว) → ได้เลขใหม่")
        void noReservation_generatesNewCode() {
            echoSaves();
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 120.0)));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.ALACARTE, 1,
                    CheckoutMethod.PROMPTPAY);

            assertThat(bill.getOrdCode()).isEqualTo(new OrderCodeGenerator().generate(50L));
        }

        @Test
        @DisplayName("บิลรอจ่ายแถวเดิมยังอยู่ (สลับวิธีจ่าย) → เขียนทับแถวเดิม เลขไม่เปลี่ยน")
        void switchingMethod_keepsSameBillRow() {
            echoSaves();
            OrderEntity open = new OrderEntity();
            open.setId(40L);
            open.setOrdCode("ORD-KEEP");
            open.setOrderType("dine-in");
            open.setPaymentStatus(PaymentStateService.AWAITING);
            when(orderRepository.findByEmailAndPaymentStatus(EMAIL, PaymentStateService.VERIFYING))
                    .thenReturn(List.of());
            when(orderRepository.findByEmailAndPaymentStatus(EMAIL, PaymentStateService.AWAITING))
                    .thenReturn(List.of(open));
            when(dineInOrderRepository.findByEmailOrderByCreatedAtDesc(EMAIL))
                    .thenReturn(List.of(tableOrder(1L, "5", "completed", 120.0)));

            OrderEntity bill = service.prepareBill(EMAIL, "5", DineInBillService.DineType.BUFFET, 2,
                    CheckoutMethod.TRANSFER);

            assertThat(bill.getId()).isEqualTo(40L);
            assertThat(bill.getOrdCode()).isEqualTo("ORD-KEEP");
            verifyNoInteractions(reservationRepository);
        }
    }
}
