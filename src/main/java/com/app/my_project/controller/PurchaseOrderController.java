package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.dto.request.PurchaseOrderRequest;
import com.app.my_project.dto.response.PurchaseReport;
import com.app.my_project.service.PurchaseOrderCsv;
import com.app.my_project.service.PurchaseOrderService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

/**
 * ใบสั่งซื้อถึง Supplier (แอดมินเท่านั้น — SecurityConfig ADMIN_ONLY) — BUSINESS_RULES.md ข้อ 12
 *
 * GET   /api/purchase-orders?supplierId=
 * POST  /api/purchase-orders                     { supplierId, note, lines: [{ supplyItemId, qty, unitPrice }] }
 * PUT   /api/purchase-orders/{id}/lines          { note, lines }
 * PATCH /api/purchase-orders/{id}/status         { status }         pending / confirmed / delivered / rejected
 * PATCH /api/purchase-orders/{id}/payment-status { paymentStatus }  unpaid / paid
 * GET   /api/purchase-orders/report?from=&to=    (YYYY-MM-DD ช่วงวันที่สั่ง)
 * GET   /api/purchase-orders/export?from=&to=    CSV
 */
@RestController
@RequestMapping("/api/purchase-orders")
public class PurchaseOrderController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);
    private static final String BAD_RANGE = "วันที่เริ่มต้องไม่หลังวันที่สิ้นสุด";

    private final PurchaseOrderService service;

    public PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) Long supplierId) {
        return ApiResponse.ok(Map.of("purchaseOrders", service.list(supplierId)));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody PurchaseOrderRequest request) {
        return respond(service.create(request));
    }

    @PutMapping("/{id}/lines")
    public ResponseEntity<Map<String, Object>> replaceLines(@PathVariable Long id, @RequestBody PurchaseOrderRequest request) {
        return respond(service.replaceLines(id, request));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<Map<String, Object>> changeStatus(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return respond(service.changeStatus(id, body.get("status")));
    }

    @PatchMapping("/{id}/payment-status")
    public ResponseEntity<Map<String, Object>> changePayment(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return respond(service.changePayment(id, body.get("paymentStatus")));
    }

    @GetMapping("/report")
    public ResponseEntity<Map<String, Object>> report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (from.isAfter(to)) return ApiResponse.badRequest(BAD_RANGE);
        PurchaseReport report = PurchaseReport.of(service.orderedBetween(from, to), service.categoriesById(), from, to);
        return ApiResponse.ok(Map.of("report", report));
    }

    @GetMapping("/export")
    public ResponseEntity<String> export(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (from.isAfter(to)) return ResponseEntity.badRequest().body(BAD_RANGE);
        String csv = PurchaseOrderCsv.of(service.orderedBetween(from, to), service.categoriesById());
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"purchase-orders_" + from + "_" + to + ".csv\"")
                .body(csv);
    }

    static ResponseEntity<Map<String, Object>> respond(PurchaseOrderService.Result r) {
        return switch (r.outcome()) {
            case OK -> ApiResponse.ok(Map.of("purchaseOrder", r.po()));
            case NOT_FOUND -> ApiResponse.notFound("ไม่พบใบสั่งซื้อ");
            case INVALID -> ApiResponse.badRequest(
                    "รายการไม่ถูกต้อง: ต้องมีอย่างน้อย 1 รายการ จำนวนมากกว่า 0 ราคาไม่ติดลบ และไม่เลือกรายการซ้ำ");
            case SUPPLIER_UNAVAILABLE -> ApiResponse.error(HttpStatus.CONFLICT, "Supplier นี้ถูกระงับหรือไม่มีในระบบ");
            case ITEM_UNAVAILABLE -> ApiResponse.error(HttpStatus.CONFLICT, "มีรายการที่ถูกปิดใช้หรือไม่มีในระบบ");
            case LOCKED -> ApiResponse.error(HttpStatus.CONFLICT, "ใบสั่งซื้อนี้รับของหรือปฏิเสธไปแล้ว แก้ไขไม่ได้");
            case ALREADY_PAID -> ApiResponse.error(HttpStatus.CONFLICT, "ใบสั่งซื้อนี้จ่ายเงินแล้ว ปฏิเสธไม่ได้");
        };
    }
}
