package com.app.my_project.service;

import com.app.my_project.common.CartMode;
import com.app.my_project.common.CheckoutMethod;
import com.app.my_project.common.OrderCodeGenerator;
import com.app.my_project.common.ProductQuantityHelper;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.entity.DineInOrderItemEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.entity.OrderItemEntity;
import com.app.my_project.repository.DineInOrderItemRepository;
import com.app.my_project.repository.DineInOrderRepository;
import com.app.my_project.repository.OrderItemRepository;
import com.app.my_project.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * ทานในร้าน: สั่งอาหารเข้าครัว และออกบิลเรียกเก็บเงิน
 *
 * ═══ ราคาคิดที่ server เท่านั้น ═══
 * ออเดอร์โต๊ะคิดจากตะกร้าทานในร้าน (tb_cart.cart_mode = dinein) ผ่าน PricingService
 * บุฟเฟต์คิดจากราคาต่อคนของร้าน × จำนวนคน — ไม่รับตัวเลขราคาจาก browser เลย
 * เพราะยอดบิลถูกนำไปตัดบัตร / ออก QR จริง
 *
 * ═══ มื้ออาหาร (session) ═══
 * ออเดอร์โต๊ะที่ยังไม่จ่ายของลูกค้าคนนี้ = มื้อเดียวกัน เริ่มนับจากออเดอร์แรก จบเมื่อบิลจ่ายแล้ว
 * ประเภทการทาน (à la carte / บุฟเฟต์) ล็อกตามออเดอร์แรกของมื้อ — เปลี่ยนกลางมื้อไม่ได้
 * บุฟเฟต์สั่งได้ BUFFET_DURATION นับจากออเดอร์แรก เกินแล้วสั่งเพิ่มไม่ได้ (เรียกเก็บเงินได้ตามปกติ)
 *
 * ═══ บิลกับออเดอร์โต๊ะ ═══
 * บิล = หนึ่งแถวใน tb_orders (order_type = dine-in) ที่รวมออเดอร์โต๊ะที่เสิร์ฟแล้ว (bill_order_id ชี้มาที่บิล)
 * บิลที่ไม่ได้เงินถูกลบทิ้ง แล้วออเดอร์โต๊ะถูกปลดให้เรียกบิลใหม่ได้ (PaymentStateService.discardUnpaid)
 */
@Service
public class DineInBillService {

    private static final Logger log = LoggerFactory.getLogger(DineInBillService.class);

    /** ราคาบุฟเฟต์ต่อคน (บาท) — ต้องตรงกับที่หน้า order-mode แสดง */
    public static final double BUFFET_PRICE_PER_PERSON = 1599.0;
    /** โต๊ะใหญ่สุดของร้านรับได้ 8 คน */
    public static final int MAX_BUFFET_PAX = 8;
    /** เวลาสั่งอาหารของบุฟเฟต์ นับจากออเดอร์แรกของมื้อ */
    public static final Duration BUFFET_DURATION = Duration.ofMinutes(100);
    private static final int MAX_TABLE_NO_LENGTH = 10;
    /** หมายเหตุถึงครัวยาวได้ไม่เกินนี้ (ตรงกับคอลัมน์ tb_dinein_orders.note) */
    public static final int MAX_NOTE_LENGTH = 200;

    private static final String DINE_IN = "dine-in";
    private static final String SERVED = "completed";

    public enum DineType {
        ALACARTE("alacarte"), BUFFET("buffet");

        private final String value;

        DineType(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }

        /** ไม่ส่งมา / ไม่รู้จัก = à la carte */
        public static DineType parse(String raw) {
            return BUFFET.value.equalsIgnoreCase(raw == null ? "" : raw.trim()) ? BUFFET : ALACARTE;
        }
    }

    /**
     * มื้อที่กำลังทานอยู่
     *
     * @param startedAt เวลาออเดอร์แรกของมื้อ
     */
    public record DiningSession(DineType dineType, LocalDateTime startedAt) {

        /** หมดเวลาสั่ง (เฉพาะบุฟเฟต์) — null = ไม่จำกัดเวลา */
        public LocalDateTime orderingEndsAt() {
            return dineType == DineType.BUFFET ? startedAt.plus(BUFFET_DURATION) : null;
        }

        public boolean canOrderAt(LocalDateTime now) {
            LocalDateTime endsAt = orderingEndsAt();
            return endsAt == null || now.isBefore(endsAt);
        }

        /** วินาทีที่เหลือให้สั่ง (บุฟเฟต์) — ไม่ติดลบ, null = ไม่จำกัดเวลา */
        public Long secondsLeftAt(LocalDateTime now) {
            LocalDateTime endsAt = orderingEndsAt();
            return endsAt == null ? null : Math.max(0, Duration.between(now, endsAt).toSeconds());
        }
    }

    /** คำขอที่ทำต่อไม่ได้ — status คือ HTTP status ที่ควรตอบ */
    public static class BillException extends RuntimeException {
        private final HttpStatus status;

        public BillException(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }

        public HttpStatus status() {
            return status;
        }
    }

    private final DineInOrderRepository dineInOrderRepository;
    private final DineInOrderItemRepository dineInOrderItemRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final PricingService pricingService;
    private final StockService stockService;
    private final CartService cartService;
    private final PaymentStateService paymentStateService;
    private final PaymentReconciler paymentReconciler;
    private final OrderCodeGenerator codeGenerator;
    private final OrderCodeService orderCodeService;
    private final ProductQuantityHelper qtyHelper;
    private final StoreBranchService branches;
    private final Clock clock;

    public DineInBillService(DineInOrderRepository dineInOrderRepository,
            DineInOrderItemRepository dineInOrderItemRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            PricingService pricingService,
            StockService stockService,
            CartService cartService,
            PaymentStateService paymentStateService,
            PaymentReconciler paymentReconciler,
            OrderCodeGenerator codeGenerator,
            OrderCodeService orderCodeService,
            ProductQuantityHelper qtyHelper,
            StoreBranchService branches,
            Clock clock) {
        this.dineInOrderRepository = dineInOrderRepository;
        this.dineInOrderItemRepository = dineInOrderItemRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.pricingService = pricingService;
        this.stockService = stockService;
        this.cartService = cartService;
        this.paymentStateService = paymentStateService;
        this.paymentReconciler = paymentReconciler;
        this.codeGenerator = codeGenerator;
        this.orderCodeService = orderCodeService;
        this.qtyHelper = qtyHelper;
        this.branches = branches;
        this.clock = clock;
    }

    // ═════════════════════════════════════════════════════════════════
    // สั่งอาหารเข้าครัว
    // ═════════════════════════════════════════════════════════════════

    /**
     * ส่งตะกร้าทานในร้านเข้าครัว → ออเดอร์โต๊ะใหม่ 1 ใบ + ตัด stock + ล้างตะกร้าทานในร้าน
     *
     * @param requestedBranch สาขาที่ลูกค้านั่ง — ใช้เฉพาะออเดอร์แรกของมื้อ (ย้ายสาขากลางมื้อไม่ได้) · ตัดของจากสาขานี้
     * @param requestedType ประเภทการทานที่ลูกค้าเลือก — ใช้เฉพาะออเดอร์แรกของมื้อ
     *                      ออเดอร์ถัดไปใช้ประเภทของมื้อเสมอ (กันสลับเป็น à la carte เพื่อเลี่ยงเวลาบุฟเฟต์)
     * @param note          หมายเหตุถึงครัว (ไม่บังคับ, ไม่เกิน MAX_NOTE_LENGTH ตัวอักษร)
     * @throws BillException ไม่ระบุสาขาหรือโต๊ะ / หมายเหตุยาวเกิน / บุฟเฟต์หมดเวลาสั่งแล้ว
     * @throws PricingService.CartValidationException ตะกร้าว่าง / ของหมด / ปิดขาย
     */
    @Transactional
    public DineInOrderEntity placeTableOrder(String email, Long requestedBranch, String tableNo, DineType requestedType,
            String note) {
        String table = tableNo == null ? "" : tableNo.trim();
        if (table.isEmpty() || table.length() > MAX_TABLE_NO_LENGTH)
            throw new BillException(HttpStatus.BAD_REQUEST, "กรุณาระบุเลขโต๊ะ");
        String kitchenNote = cleanNote(note);

        Optional<DiningSession> session = currentSession(email, table);
        if (session.isPresent() && !session.get().canOrderAt(now()))
            throw new BillException(HttpStatus.CONFLICT, "หมดเวลาบุฟเฟต์ " + BUFFET_DURATION.toMinutes()
                    + " นาทีแล้ว สั่งอาหารเพิ่มไม่ได้ กรุณาเรียกเก็บเงิน");
        DineType dineType = session.map(DiningSession::dineType).orElse(requestedType);

        Long branchId = mealBranch(email).orElseGet(() -> {
            if (!branches.isActive(requestedBranch))
                throw new BillException(HttpStatus.BAD_REQUEST, "กรุณาเลือกสาขาที่นั่งทาน");
            return requestedBranch;
        });

        PricingService.PricedCart cart = pricingService.priceCart(email, CartMode.DINE_IN, branchId);

        DineInOrderEntity order = new DineInOrderEntity();
        order.setEmail(email);
        order.setBranchId(branchId);
        order.setTableNo(table);
        order.setDineType(dineType.value());
        order.setNote(kitchenNote);
        order.setSubtotal(cart.subtotal());
        order.setTotal(cart.subtotal());
        order.setOrderStatus("pending");
        order.setCreatedAt(now());
        DineInOrderEntity saved = dineInOrderRepository.save(order);
        saved.setOrdCode(codeGenerator.generate(saved.getId()));
        dineInOrderRepository.save(saved);

        for (PricingService.PricedLine line : cart.lines()) {
            DineInOrderItemEntity item = new DineInOrderItemEntity();
            item.setOrderId(saved.getId());
            item.setProductId(line.productId());
            item.setProductName(line.productName());
            item.setPrice(line.unitPrice());
            item.setQuantity(line.displayQuantity()); // ออเดอร์โต๊ะเก็บเป็น "ออเดอร์" (บิลแปลงเป็น "ชิ้น" ตอนคัดลอก)
            item.setSelectedOption(line.selectedOption());
            item.setNote(line.note());
            item.setImage(line.image());
            dineInOrderItemRepository.save(item);

            stockService.decreaseStock(branchId, line.productId(), line.rawQuantity());
        }

        cartService.clear(email, CartMode.DINE_IN);
        log.info("🍳 โต๊ะ {} สั่ง {} ({} รายการ, ฿{})", table, saved.getOrdCode(), cart.lines().size(), cart.subtotal());
        return saved;
    }

    // ═════════════════════════════════════════════════════════════════
    // เรียกเก็บบิล
    // ═════════════════════════════════════════════════════════════════

    /**
     * เตรียมบิลรอจ่าย (awaiting_payment) ของออเดอร์โต๊ะที่เสิร์ฟแล้ว — ยังไม่ออกช่องทางจ่ายเงิน
     *
     * กดเรียกบิลซ้ำ (เช่น สลับวิธีจ่าย) ใช้แถวบิลเดิมเขียนทับ เลขบิลจึงไม่เปลี่ยน
     * ประเภทการทานมาจากออเดอร์ของมื้อ — ค่าที่ client ส่งมาใช้เฉพาะออเดอร์เก่าที่ยังไม่มีประเภทเก็บไว้
     *
     * @param tableNo       null/ว่าง = ทุกโต๊ะของลูกค้าคนนี้
     * @param requestedType ประเภทที่ client ส่งมา (สำรองสำหรับออเดอร์เก่า)
     * @param pax           จำนวนคน (เฉพาะบุฟเฟต์)
     * @throws BillException ไม่มีออเดอร์ให้เก็บเงิน / จำนวนคนผิด / มีรอบจ่ายเงินที่ยังไม่จบ
     */
    @Transactional
    public OrderEntity prepareBill(String email, String tableNo, DineType requestedType, int pax,
            CheckoutMethod method) {
        DineType dineType = recordedTypeOf(activeTableOrders(email, tableNo)).orElse(requestedType);
        if (dineType == DineType.BUFFET && (pax < 1 || pax > MAX_BUFFET_PAX))
            throw new BillException(HttpStatus.BAD_REQUEST, "จำนวนคนต้องอยู่ระหว่าง 1-" + MAX_BUFFET_PAX + " คน");

        // ปิดรอบจ่ายเงินเก่าก่อน — บิลที่จ่ายแล้วแต่ webhook ยังไม่มาจะกลายเป็น paid และไม่ถูกเรียกเก็บซ้ำ
        Set<Long> locked = paymentReconciler.settleAwaiting(email, DINE_IN);
        rejectIfPaymentInProgress(email, locked);

        // เก็บเงินทีเดียวทั้งมื้อ — ถ้ามีรอบที่ครัวยังทำไม่เสร็จ ลูกค้าจะได้ไม่จ่ายขาดรอบนั้นไป
        List<DineInOrderEntity> served = activeTableOrders(email, tableNo);
        if (served.isEmpty())
            throw new BillException(HttpStatus.BAD_REQUEST, "ไม่มีออเดอร์สำหรับเรียกเก็บเงิน");
        if (served.stream().anyMatch(o -> !SERVED.equals(o.getOrderStatus())))
            throw new BillException(HttpStatus.CONFLICT, "ยังมีรอบที่ครัวกำลังทำ เช็กบิลได้เมื่อทุกรอบเสร็จแล้ว");

        OrderEntity bill = reusableBill(email, locked);
        double total = dineType == DineType.BUFFET
                ? round2(BUFFET_PRICE_PER_PERSON * pax)
                : round2(served.stream().mapToDouble(DineInOrderEntity::getTotal).sum());

        String table = served.get(0).getTableNo();
        bill.setEmail(email);
        bill.setBranchId(served.get(0).getBranchId());
        bill.setSubtotal(total);
        bill.setShipping(0.0);
        bill.setTotal(total);
        bill.setPaymentMethod(method.storedValue());
        bill.setPaymentStatus(PaymentStateService.AWAITING); // paid ได้จาก Stripe หรือแอดมินยืนยันยอดโอนเท่านั้น
        bill.setOrderType(DINE_IN);
        bill.setOrderStatus("pending");
        bill.setDineType(dineType.value());
        bill.setBuffetPax(dineType == DineType.BUFFET ? pax : null);
        bill.setBuffetPricePerPerson(dineType == DineType.BUFFET ? BUFFET_PRICE_PER_PERSON : null);
        bill.setNote("โต๊ะ " + table + (dineType == DineType.BUFFET ? " | Buffet " + pax + " คน" : ""));
        bill.setStripePaymentIntentId(null);
        bill.setPaymentId(null);
        bill.setSlipImage(null);
        bill.setCreatedAt(now());
        OrderEntity saved = orderRepository.save(bill);
        if (saved.getOrdCode() == null || saved.getOrdCode().isBlank()) {
            // บิลใหม่ แต่ถ้ารอบก่อนยังไม่ได้เงิน ใช้เลขเดิม — เลขเปลี่ยนเมื่อจ่ายสำเร็จเท่านั้น (BUSINESS_RULES.md)
            saved.setOrdCode(orderCodeService.codeForNewOrder(email, DINE_IN, saved.getId()));
            saved = orderRepository.save(saved);
        }

        linkServedOrders(saved, served);
        log.info("🧾 บิล {} โต๊ะ {} ยอด ฿{} ({}, {})", saved.getOrdCode(), table, total,
                dineType.value(), method.requestValue());
        return saved;
    }

    /**
     * มื้อที่ลูกค้ากำลังทานอยู่ — empty = ยังไม่ได้สั่งอะไร (หรือจ่ายบิลไปแล้ว)
     *
     * @param tableNo null/ว่าง = ทุกโต๊ะของลูกค้าคนนี้
     */
    public Optional<DiningSession> currentSession(String email, String tableNo) {
        List<DineInOrderEntity> active = activeTableOrders(email, tableNo);
        return active.stream()
                .map(DineInOrderEntity::getCreatedAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .map(start -> new DiningSession(recordedTypeOf(active).orElse(DineType.ALACARTE), start));
    }

    /**
     * หมายเหตุถึงครัว: ตัดช่องว่างหัวท้าย และอักขระควบคุม (ขึ้นบรรทัดใหม่ / tab) ให้เป็นช่องว่างเดียว
     *
     * @return null ถ้าไม่มีข้อความ
     * @throws BillException ยาวเกิน MAX_NOTE_LENGTH
     */
    static String cleanNote(String note) {
        if (note == null)
            return null;
        String cleaned = note.replaceAll("\\p{Cntrl}+", " ").replaceAll("\\s{2,}", " ").trim();
        if (cleaned.isEmpty())
            return null;
        if (cleaned.length() > MAX_NOTE_LENGTH)
            throw new BillException(HttpStatus.BAD_REQUEST, "หมายเหตุถึงครัวยาวได้ไม่เกิน " + MAX_NOTE_LENGTH + " ตัวอักษร");
        return cleaned;
    }

    /** เวลาปัจจุบันของ server (ฉีด Clock เข้ามาเพื่อให้ทดสอบเรื่องเวลาได้) */
    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** ประเภทการทานที่บันทึกไว้กับออเดอร์แรกของมื้อ (ออเดอร์เก่าที่ไม่มีค่า = empty) */
    private static Optional<DineType> recordedTypeOf(List<DineInOrderEntity> orders) {
        return orders.stream()
                .filter(o -> o.getDineType() != null && o.getCreatedAt() != null)
                .min(Comparator.comparing(DineInOrderEntity::getCreatedAt))
                .map(o -> DineType.parse(o.getDineType()));
    }

    /** สาขาของมื้อที่ยังไม่จ่าย — ลูกค้าหนึ่งคนมีมื้อค้างได้มื้อเดียว */
    private Optional<Long> mealBranch(String email) {
        return activeTableOrders(email, null).stream()
                .map(DineInOrderEntity::getBranchId).filter(Objects::nonNull).findFirst();
    }

    /** ออเดอร์โต๊ะที่ยังไม่ถูกยกเลิกและยังไม่จ่าย */
    public List<DineInOrderEntity> activeTableOrders(String email, String tableNo) {
        boolean anyTable = tableNo == null || tableNo.isBlank();
        return dineInOrderRepository.findByEmailOrderByCreatedAtDesc(email).stream()
                .filter(o -> anyTable || tableNo.equals(o.getTableNo()))
                .filter(o -> !"cancelled".equals(o.getOrderStatus()) && !"paid".equals(o.getPaymentStatus()))
                .toList();
    }

    /**
     * ห้ามออกบิลซ้อนกับรอบที่ยังไม่จบ
     *  - แจ้งโอนแล้ว รอแอดมินตรวจยอด → ถ้าออกบิลใหม่ ลูกค้าอาจจ่ายสองรอบ
     *  - กำลังตัดเงิน / ถาม Stripe ไม่สำเร็จ (locked และยังรอจ่าย)
     */
    private void rejectIfPaymentInProgress(String email, Set<Long> locked) {
        boolean verifying = orderRepository.findByEmailAndPaymentStatus(email, PaymentStateService.VERIFYING)
                .stream().anyMatch(o -> DINE_IN.equals(o.getOrderType()));
        if (verifying)
            throw new BillException(HttpStatus.CONFLICT, "แจ้งโอนแล้ว กรุณารอร้านตรวจสอบยอด");

        boolean inFlight = orderRepository.findByEmailAndPaymentStatus(email, PaymentStateService.AWAITING)
                .stream().anyMatch(o -> DINE_IN.equals(o.getOrderType()) && locked.contains(o.getId()));
        if (inFlight)
            throw new BillException(HttpStatus.CONFLICT, "กำลังตรวจสอบการชำระเงินรอบก่อน กรุณาลองใหม่อีกครั้ง");
    }

    /**
     * บิลรอจ่ายแถวล่าสุดของลูกค้า (intent ถูกยกเลิกแล้วใน settleAwaiting) เอามาเขียนทับ
     * แถวเกินมาลบทิ้ง — ลูกค้าหนึ่งคนมีบิลรอจ่ายได้ใบเดียว
     */
    private OrderEntity reusableBill(String email, Set<Long> locked) {
        List<OrderEntity> open = orderRepository.findByEmailAndPaymentStatus(email, PaymentStateService.AWAITING)
                .stream()
                .filter(o -> DINE_IN.equals(o.getOrderType()) && !locked.contains(o.getId()))
                .sorted(Comparator.comparing(OrderEntity::getId).reversed())
                .toList();
        if (open.isEmpty())
            return new OrderEntity();

        open.stream().skip(1).forEach(o -> paymentStateService.discardUnpaid(o.getId(), "ลูกค้าเรียกบิลใหม่"));
        OrderEntity keep = open.get(0);
        orderItemRepository.deleteByOrderId(keep.getId());
        return keep;
    }

    /** ผูกออเดอร์โต๊ะเข้ากับบิล แล้วคัดลอกรายการไป tb_order_items (ให้หน้าแอดมิน/ใบเสร็จใช้ได้เหมือนออนไลน์) */
    private void linkServedOrders(OrderEntity bill, List<DineInOrderEntity> served) {
        for (DineInOrderEntity order : served) {
            order.setBillOrderId(bill.getId());
            order.setPaymentStatus(PaymentStateService.AWAITING);
            dineInOrderRepository.save(order);

            for (DineInOrderItemEntity item : dineInOrderItemRepository.findByOrderId(order.getId())) {
                OrderItemEntity copy = new OrderItemEntity();
                copy.setOrderId(bill.getId());
                copy.setProductId(item.getProductId());
                copy.setProductName(item.getProductName());
                copy.setPrice(item.getPrice());
                /*
                 * tb_order_items ทั้งระบบเก็บ quantity เป็น "ชิ้น" (เค้ก 1 ปอนด์ = 8)
                 * ออเดอร์โต๊ะเก็บเป็น "ออเดอร์" ถ้าคัดลอกตรงๆ หน้าเว็บจะหาร 8 ได้ 0
                 */
                copy.setQuantity(qtyHelper.toRawQty(item.getQuantity(), item.getSelectedOption()));
                copy.setSelectedOption(item.getSelectedOption());
                copy.setNote(item.getNote());
                copy.setImage(item.getImage());
                copy.setCancelledQty(0);
                orderItemRepository.save(copy);
            }
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
