package com.app.my_project.controller;

import com.app.my_project.common.CheckoutMethod;
import com.app.my_project.common.OrderBranchFilter;
import com.app.my_project.common.ProductQuantityHelper;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.entity.DineInOrderItemEntity;
import com.app.my_project.entity.OrderEntity;
import com.app.my_project.repository.DineInOrderItemRepository;
import com.app.my_project.repository.DineInOrderRepository;
import com.app.my_project.service.DineInBillService;
import com.app.my_project.service.JwtService;
import com.app.my_project.service.OrderBranchService;
import com.app.my_project.service.PaymentStarter;
import com.app.my_project.service.PaymentStateService;
import com.app.my_project.service.PricingService;
import com.app.my_project.service.StockService;
import com.app.my_project.service.StoreBranchService;
import com.app.my_project.service.StripeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;


/**
 * ทานในร้าน — สั่งอาหารเข้าครัว เรียกเก็บบิล และหน้าจัดการของแอดมิน
 *
 * ตรรกะสั่งอาหาร/ออกบิลอยู่ที่ DineInBillService
 * หลังออกบิลแล้ว หน้าเว็บใช้ /api/checkout/status | cancel | transfer/{id}/submit
 * ร่วมกับฝั่งออนไลน์ (panel จ่ายเงินชุดเดียวกัน)
 */
@RestController
@RequestMapping("/api/dinein")
public class DineInOrderController {

    public DineInOrderController(
            DineInOrderRepository dineInOrderRepository,
            DineInOrderItemRepository dineInOrderItemRepository,
            StockService stockService,
            JwtService jwtService,
            ProductQuantityHelper qtyHelper,
            StripeService stripeService,
            PaymentStateService paymentStateService,
            DineInBillService billService,
            PaymentStarter paymentStarter,
            OrderBranchService orderBranches,
            StoreBranchService storeBranches) {
        this.dineInOrderRepository = dineInOrderRepository;
        this.dineInOrderItemRepository = dineInOrderItemRepository;
        this.stockService = stockService;
        this.jwtService = jwtService;
        this.qtyHelper = qtyHelper;
        this.stripeService = stripeService;
        this.paymentStateService = paymentStateService;
        this.billService = billService;
        this.paymentStarter = paymentStarter;
        this.orderBranches = orderBranches;
        this.storeBranches = storeBranches;
    }

    private static final Logger log = LoggerFactory.getLogger(DineInOrderController.class);

    private final DineInOrderRepository dineInOrderRepository;

    private final DineInOrderItemRepository dineInOrderItemRepository;

    private final StockService stockService;

    private final JwtService jwtService;

    private final ProductQuantityHelper qtyHelper;

    private final StripeService stripeService;

    private final PaymentStateService paymentStateService;

    private final DineInBillService billService;

    private final PaymentStarter paymentStarter;

    private final OrderBranchService orderBranches;

    private final StoreBranchService storeBranches;

    // ✅ FIX #3: สถานะที่อนุญาตให้ admin เปลี่ยนได้
    private static final Set<String> VALID_STATUSES = Set.of(
            "pending", "preparing", "ready", "completed");

    private static String currentEmail() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }

    /**
     * ส่งตะกร้าทานในร้านเข้าครัว
     *
     * body: { branchId, tableNo, dineType, note } — รายการและราคามาจากตะกร้าทานในร้านของลูกค้า (คิดราคาที่ server)
     * note = หมายเหตุถึงครัว (ไม่บังคับ)
     * dineType ใช้เฉพาะออเดอร์แรกของมื้อ / บุฟเฟต์ที่หมดเวลาแล้ว → 409
     */
    @PostMapping("/orders")
    public ResponseEntity<?> createOrder(@RequestBody Map<String, Object> request) {
        try {
            DineInOrderEntity saved = billService.placeTableOrder(currentEmail(), asLong(request.get("branchId")),
                    asString(request.get("tableNo")),
                    DineInBillService.DineType.parse(asString(request.get("dineType"))),
                    asString(request.get("note")));
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "orderId", saved.getId(),
                    "ordCode", saved.getOrdCode(),
                    "total", saved.getTotal()));
        } catch (DineInBillService.BillException e) {
            return fail(e.status(), e.getMessage());
        } catch (PricingService.CartValidationException e) {
            return fail(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * ลูกค้ากดเรียกเก็บบิล → เตรียมบิลแล้วออกช่องทางจ่ายเงินตามที่เลือก
     *
     * body: { tableNo, dineType: alacarte|buffet, buffetPax, paymentMethod: promptpay|card|transfer }
     * ยอดเงินคิดที่ server ทั้งหมด (DineInBillService) — ไม่รับราคาจาก client
     *
     * ไม่ตัด stock ตรงนี้ — ของถูกตัดตอนสั่งที่โต๊ะและกินไปแล้ว บิลเป็นแค่การเก็บเงิน
     */
    @PostMapping("/request-bill")
    public ResponseEntity<?> requestBill(@RequestBody Map<String, Object> request) {
        String email = currentEmail();

        // ไม่ส่งวิธีจ่ายมา = QR ของ Stripe (พฤติกรรมเดิม)
        String rawMethod = asString(request.get("paymentMethod"));
        Optional<CheckoutMethod> method = CheckoutMethod.parse(rawMethod == null ? "promptpay" : rawMethod);
        if (method.isEmpty())
            return fail(HttpStatus.BAD_REQUEST, "กรุณาเลือกวิธีชำระเงิน");
        if (method.get().viaStripe() && !stripeService.isEnabled())
            return fail(HttpStatus.SERVICE_UNAVAILABLE, "ระบบชำระเงินยังไม่พร้อมใช้งาน");

        int pax;
        try {
            pax = request.get("buffetPax") == null ? 1 : Integer.parseInt(request.get("buffetPax").toString());
        } catch (NumberFormatException e) {
            return fail(HttpStatus.BAD_REQUEST, "จำนวนคนไม่ถูกต้อง");
        }

        OrderEntity bill;
        try {
            bill = billService.prepareBill(email, asString(request.get("tableNo")),
                    DineInBillService.DineType.parse(asString(request.get("dineType"))), pax, method.get());
        } catch (DineInBillService.BillException e) {
            return fail(e.status(), e.getMessage());
        }

        try {
            Map<String, Object> resp = new HashMap<>(
                    paymentStarter.start(bill, bill.getTotal(), email, method.get()));
            resp.put("success", true);
            resp.put("method", method.get().requestValue());
            resp.put("orderId", bill.getId());
            resp.put("ordCode", bill.getOrdCode());
            resp.put("total", bill.getTotal());
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            log.error("ออกช่องทางจ่ายเงินของบิล {} ไม่สำเร็จ", bill.getId(), e);
            paymentStateService.discardUnpaid(bill.getId(), "เริ่มการชำระเงินไม่สำเร็จ");
            return fail(HttpStatus.INTERNAL_SERVER_ERROR, "เรียกเก็บบิลไม่สำเร็จ กรุณาลองใหม่");
        }
    }

    /**
     * มื้อที่กำลังทาน — หน้าเว็บใช้แสดงเวลาบุฟเฟต์ที่เหลือ และปิดปุ่มสั่งเมื่อหมดเวลา
     *
     * เวลาที่เหลือคิดที่ server (secondsLeft) หน้าเว็บนับถอยหลังต่อเอง ไม่ต้องเทียบนาฬิกาเครื่องลูกค้า
     */
    @GetMapping("/session")
    public ResponseEntity<?> session(@RequestParam(required = false) String tableNo) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("success", true);
        resp.put("buffetMinutes", DineInBillService.BUFFET_DURATION.toMinutes());
        billService.currentSession(currentEmail(), tableNo).ifPresentOrElse(s -> {
            resp.put("active", true);
            resp.put("dineType", s.dineType().value());
            resp.put("canOrder", s.canOrderAt(billService.now()));
            resp.put("secondsLeft", s.secondsLeftAt(billService.now()));
        }, () -> {
            resp.put("active", false);
            resp.put("canOrder", true);
        });
        return ResponseEntity.ok(resp);
    }

    private static ResponseEntity<?> fail(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("success", false, "message", message));
    }

    private static String asString(Object v) {
        return v == null ? null : v.toString().trim();
    }

    private static Long asLong(Object v) {
        try {
            return v == null ? null : Long.valueOf(v.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static ResponseEntity<Map<String, Object>> otherBranch() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("success", false, "message", "รอบอาหารนี้เป็นของสาขาอื่น"));
    }

    // ✅ User ดูออเดอร์ของตัวเอง
    @GetMapping("/my-orders")
    public ResponseEntity<?> getMyOrders(@RequestParam(required = false) String tableNo) {
        try {
            List<DineInOrderEntity> filtered = billService.activeTableOrders(currentEmail(), tableNo);

            Map<Long, String> branchNames = storeBranches.names();
            List<Map<String, Object>> result = new ArrayList<>();
            for (DineInOrderEntity order : filtered) {
                List<DineInOrderItemEntity> items = dineInOrderItemRepository.findByOrderId(order.getId());
                List<Map<String, Object>> itemList = new ArrayList<>();
                for (DineInOrderItemEntity item : items) {
                    Map<String, Object> i = new HashMap<>();
                    i.put("id", item.getId());
                    i.put("productId", item.getProductId());
                    i.put("productName", item.getProductName());
                    i.put("price", item.getPrice());
                    i.put("quantity", item.getQuantity());
                    i.put("selectedOption", item.getSelectedOption());
                    i.put("note", item.getNote());
                    i.put("image", item.getImage());
                    itemList.add(i);
                }
                Map<String, Object> o = new HashMap<>();
                o.put("id", order.getId());
                o.put("ordCode", order.getOrdCode());
                o.put("orderStatus", order.getOrderStatus());
                o.put("tableNo", order.getTableNo());
                o.put("branchId", order.getBranchId());
                o.put("branchName", StoreBranchService.displayName(branchNames, order.getBranchId()));
                o.put("note", order.getNote());
                o.put("dineType", order.getDineType());
                o.put("total", order.getTotal());
                o.put("subtotal", order.getSubtotal());
                o.put("createdAt", order.getCreatedAt().toString());
                o.put("items", itemList);
                o.put("paymentStatus", order.getPaymentStatus());
                result.add(o);
            }
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.ok(new ArrayList<>());
        }
    }

    // ✅ Admin ดูทุกออเดอร์
    @GetMapping("/admin/orders")
    public ResponseEntity<?> getAllOrders(@RequestParam(required = false) String branch,
            @RequestHeader(value = "Authorization", required = false) String auth) {
        Optional<OrderBranchFilter> scope = orderBranches.filterFor(auth, branch);
        if (scope.isEmpty())
            return fail(HttpStatus.FORBIDDEN, "ต้องเป็นผู้ดูแลระบบเท่านั้น");

        List<DineInOrderEntity> orders = dineInOrderRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(o -> scope.get().matches(o.getBranchId())).toList();
        Map<Long, String> branchNames = storeBranches.names();
        List<Map<String, Object>> result = new ArrayList<>();
        for (DineInOrderEntity order : orders) {
            List<DineInOrderItemEntity> items = dineInOrderItemRepository.findByOrderId(order.getId());
            Map<String, Object> o = new HashMap<>();
            o.put("id", order.getId());
            o.put("ordCode", order.getOrdCode());
            o.put("email", order.getEmail());
            o.put("tableNo", order.getTableNo());
            o.put("branchId", order.getBranchId());
            o.put("branchName", StoreBranchService.displayName(branchNames, order.getBranchId()));
            o.put("note", order.getNote());
            o.put("dineType", order.getDineType());
            o.put("orderStatus", order.getOrderStatus());
            o.put("total", order.getTotal());
            o.put("subtotal", order.getSubtotal());
            o.put("createdAt", order.getCreatedAt().toString());
            o.put("items", items);
            result.add(o);
        }
        return ResponseEntity.ok(result);
    }

    // ✅ Admin ดูรายละเอียดออเดอร์
    @GetMapping("/admin/orders/{id}")
    public ResponseEntity<?> getOrderDetail(@PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String auth) {
        return dineInOrderRepository.findById(id).map(order -> {
            if (orderBranches.isOtherBranchId(auth, order.getBranchId()))
                return otherBranch();
            List<DineInOrderItemEntity> items = dineInOrderItemRepository.findByOrderId(id);
            Map<String, Object> response = new HashMap<>();
            Map<String, Object> o = new HashMap<>();
            o.put("id", order.getId());
            o.put("ordCode", order.getOrdCode());
            o.put("email", order.getEmail());
            o.put("tableNo", order.getTableNo());
            o.put("branchId", order.getBranchId());
            o.put("branchName", StoreBranchService.displayName(storeBranches.names(), order.getBranchId()));
            o.put("note", order.getNote());
            o.put("dineType", order.getDineType());
            o.put("orderStatus", order.getOrderStatus());
            o.put("total", order.getTotal());
            o.put("subtotal", order.getSubtotal());
            o.put("createdAt", order.getCreatedAt().toString());
            response.put("order", o);
            response.put("items", items);
            return ResponseEntity.ok(response);
        }).orElse(ResponseEntity.notFound().build());
    }

    // ✅ Admin อัพเดทสถานะ
    @PutMapping("/admin/orders/{id}/status")
    public ResponseEntity<?> updateStatus(@PathVariable Long id, @RequestBody Map<String, String> request,
            @RequestHeader(value = "Authorization", required = false) String auth) {
        Map<String, Object> response = new HashMap<>();

        // ✅ FIX #3: validate สถานะ
        String newStatus = request.get("orderStatus");
        if (newStatus == null || !VALID_STATUSES.contains(newStatus)) {
            response.put("success", false);
            response.put("message", "สถานะไม่ถูกต้อง: " + newStatus
                    + " (อนุญาต: " + String.join(", ", VALID_STATUSES) + ")");
            return ResponseEntity.badRequest().body(response);
        }

        return dineInOrderRepository.findById(id).map(order -> {
            if (orderBranches.isOtherBranchId(auth, order.getBranchId()))
                return otherBranch();
            order.setOrderStatus(newStatus);
            dineInOrderRepository.save(order);

            response.put("success", true);
            return ResponseEntity.ok(response);
        }).orElseGet(() -> {
            response.put("success", false);
            response.put("message", "ไม่พบออเดอร์");
            return ResponseEntity.badRequest().body(response);
        });
    }

    // ✅ Admin ยกเลิก
    @PutMapping("/admin/orders/{id}/cancel")
    public ResponseEntity<?> cancelOrder(@PathVariable Long id,
            @RequestHeader(value = "Authorization", required = false) String auth) {
        Map<String, Object> response = new HashMap<>();
        return dineInOrderRepository.findById(id).map(order -> {
            if (orderBranches.isOtherBranchId(auth, order.getBranchId()))
                return otherBranch();
            try {
                // ✅ FIX #4: ไม่ให้ยกเลิกออเดอร์ที่เสร็จแล้วหรือจ่ายแล้ว
                if ("completed".equals(order.getOrderStatus())) {
                    response.put("success", false);
                    response.put("message", "ไม่สามารถยกเลิกออเดอร์ที่เสร็จแล้ว");
                    return ResponseEntity.badRequest().body(response);
                }
                if ("paid".equals(order.getPaymentStatus())) {
                    response.put("success", false);
                    response.put("message", "ไม่สามารถยกเลิกออเดอร์ที่ชำระเงินแล้ว");
                    return ResponseEntity.badRequest().body(response);
                }

                // ✅ คืน stock เมื่อยกเลิก
                List<DineInOrderItemEntity> items = dineInOrderItemRepository.findByOrderId(id);
                // คืนเป็น "ชิ้น" ให้ตรงกับที่ตัดไปตอนสั่ง (เค้ก 1 ปอนด์ = 8) กลับไปที่สาขาของโต๊ะ
                stockService.batchIncreaseStock(order.getBranchId(), items.stream()
                        .map(i -> new StockService.StockChange(i.getProductId(),
                                qtyHelper.toRawQty(i.getQuantity(), i.getSelectedOption())))
                        .toList());
                order.setOrderStatus("cancelled");
                dineInOrderRepository.save(order);

                response.put("success", true);
                return ResponseEntity.ok(response);
            } catch (Exception e) {
                response.put("success", false);
                response.put("message", e.getMessage());
                return ResponseEntity.badRequest().body(response);
            }
        }).orElseGet(() -> {
            response.put("success", false);
            response.put("message", "ไม่พบออเดอร์");
            return ResponseEntity.badRequest().body(response);
        });
    }

    // ✅ Admin ลบข้อมูล dine-in ทั้งหมด
    // ลบเฉพาะ tb_dinein_orders + tb_dinein_order_items เท่านั้น
    // ไม่แตะ tb_orders / tb_order_items → หน้า Manage orders และ Top Products
    // ไม่ได้รับผลกระทบ
    @DeleteMapping("/admin/orders/all")
    @Transactional
    public ResponseEntity<?> deleteAllDineIn(
            @RequestParam(required = false) String branch,
            @RequestHeader(value = "Authorization", required = false) String auth) {
        Map<String, Object> response = new HashMap<>();

        // กันไว้: ต้องเป็น admin เท่านั้น (endpoint นี้ทำลายข้อมูลถาวร)
        if (!jwtService.isAdmin(auth)) {
            response.put("success", false);
            response.put("message", "ต้องเป็นผู้ดูแลระบบเท่านั้น");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(response);
        }

        try {
            // พนักงานประจำสาขาลบได้เฉพาะของสาขาตัวเอง
            OrderBranchFilter scope = orderBranches.filterFor(auth, branch).orElse(OrderBranchFilter.ALL);
            List<DineInOrderEntity> orders = dineInOrderRepository.findAll().stream()
                    .filter(o -> scope.matches(o.getBranchId())).toList();
            List<DineInOrderItemEntity> items = orders.isEmpty() ? List.of()
                    : dineInOrderItemRepository.findByOrderIdIn(orders.stream().map(DineInOrderEntity::getId).toList());
            int itemCount = items.size();
            int orderCount = orders.size();

            // ลบตารางลูกก่อนตารางแม่ เพื่อกัน foreign key constraint
            dineInOrderItemRepository.deleteAllInBatch(items);
            dineInOrderRepository.deleteAllInBatch(orders);

            log.info("Admin ลบข้อมูล dine-in ทั้งหมด: {} orders, {} items", orderCount, itemCount);

            response.put("success", true);
            response.put("deletedOrders", orderCount);
            response.put("deletedItems", itemCount);
            response.put("message", "ลบข้อมูล dine-in ทั้งหมดแล้ว");
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("ลบข้อมูล dine-in ไม่สำเร็จ", e);
            response.put("success", false);
            response.put("message", "ลบไม่สำเร็จ: " + e.getMessage());
            return ResponseEntity.badRequest().body(response);
        }
    }
}