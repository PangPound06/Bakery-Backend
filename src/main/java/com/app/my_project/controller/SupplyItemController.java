package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.dto.request.SupplyItemRequest;
import com.app.my_project.service.SupplyItemService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * รายการของที่ร้านซื้อ (แอดมินเท่านั้น — SecurityConfig ADMIN_ONLY)
 *
 * GET   /api/supply-items
 * POST  /api/supply-items                       { name, unit, category }
 * PUT   /api/supply-items/{id}                  { name, unit, category }
 * PATCH /api/supply-items/{id}/toggle-active
 */
@RestController
@RequestMapping("/api/supply-items")
public class SupplyItemController {

    private final SupplyItemService service;

    public SupplyItemController(SupplyItemService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        return ApiResponse.ok(Map.of("items", service.list()));
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestBody SupplyItemRequest request) {
        return respond(service.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(@PathVariable Long id, @RequestBody SupplyItemRequest request) {
        return respond(service.update(id, request));
    }

    @PatchMapping("/{id}/toggle-active")
    public ResponseEntity<Map<String, Object>> toggleActive(@PathVariable Long id) {
        return respond(service.toggleActive(id));
    }

    static ResponseEntity<Map<String, Object>> respond(SupplyItemService.Result r) {
        return switch (r.outcome()) {
            case OK -> ApiResponse.ok(Map.of("item", r.item()));
            case NOT_FOUND -> ApiResponse.notFound("ไม่พบรายการนี้");
            case INVALID -> ApiResponse.badRequest("กรอกชื่อ หน่วย และเลือกประเภทให้ครบ");
            case DUPLICATE -> ApiResponse.error(HttpStatus.CONFLICT, "มีรายการชื่อนี้ในหน่วยนี้อยู่แล้ว");
        };
    }
}
