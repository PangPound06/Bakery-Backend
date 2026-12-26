package com.app.my_project.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.app.my_project.models.ProductModel;
import com.app.my_project.models.ProductRequest;
import com.app.my_project.service.JwtService;
import com.app.my_project.common.ProductStock;
import com.app.my_project.service.OrderBranchService;
import com.app.my_project.service.ProductService;

import java.util.Optional;

/**
 * ProductController — บางลงหลัง refactor:
 *  - auth ใช้ JwtService (เลิก inline auth0 JWT)
 *  - data access ย้ายไป ProductService (เลิกเขียน raw JDBC ในคอนโทรลเลอร์)
 * เหลือหน้าที่: ตรวจ auth, validate input, map ผลลัพธ์ → HTTP status
 */
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private static final Logger log = LoggerFactory.getLogger(ProductController.class);

    private final ProductService productService;
    private final JwtService jwtService;
    private final OrderBranchService branchAccess;

    public ProductController(ProductService productService, JwtService jwtService, OrderBranchService branchAccess) {
        this.productService = productService;
        this.jwtService = jwtService;
        this.branchAccess = branchAccess;
    }

    // ── Response DTOs ────────────────────────────────────────
    public static class ErrorResponse {
        private final String message;

        public ErrorResponse(String message) {
            this.message = message;
        }

        public String getMessage() {
            return message;
        }
    }

    public static class SuccessResponse {
        private final String message;
        private Long id;

        public SuccessResponse(String message) {
            this.message = message;
        }

        public SuccessResponse(String message, Long id) {
            this.message = message;
            this.id = id;
        }

        public String getMessage() {
            return message;
        }

        public Long getId() {
            return id;
        }
    }

    // ── helpers ──────────────────────────────────────────────
    /** สร้าง/แก้/ลบสินค้าได้เฉพาะแอดมิน — ลูกค้าที่ login ก็ห้าม */
    private boolean isAdmin(String authHeader) {
        return jwtService.isAdmin(authHeader);
    }

    private ResponseEntity<?> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse("เฉพาะผู้ดูแลระบบเท่านั้น"));
    }

    private ResponseEntity<?> serverError(RuntimeException e) {
        log.error("ProductController error", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("เกิดข้อผิดพลาด: " + e.getMessage()));
    }

    /** พนักงานประจำสาขาแก้จำนวนได้เฉพาะสาขาตัวเอง และสลับชนิดสต็อก (มีผลทุกสาขา) ไม่ได้ */
    private boolean changesOtherBranchStock(String authHeader, Long id, ProductRequest r) {
        return branchAccess.restrictedTo(authHeader).filter(own -> {
            boolean otherBranch = r.getBranchStocks().stream().anyMatch(s -> !own.equals(s.branchId()));
            boolean wantsFresh = r.getStockQuantity() != null && r.getStockQuantity() == ProductStock.FRESH;
            boolean switchesType = id != null && r.getStockQuantity() != null && productService.getById(id, "all")
                    .filter(p -> (p.getStockQuantity() == ProductStock.FRESH) != wantsFresh).isPresent();
            return otherBranch || switchesType;
        }).isPresent();
    }

    private static ResponseEntity<?> otherBranchStock() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse("แก้สต็อกได้เฉพาะสาขาของคุณ"));
    }

    // ── endpoints ────────────────────────────────────────────
    @GetMapping("")
    public ResponseEntity<?> getAllProducts(@RequestParam(required = false) String branch) {
        try {
            return ResponseEntity.ok(productService.getAll(branch));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getProductById(@PathVariable Long id, @RequestParam(required = false) String branch) {
        try {
            Optional<ProductModel> product = productService.getById(id, branch);
            if (product.isPresent())
                return ResponseEntity.ok(product.get());
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("ไม่พบสินค้า"));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }

    @GetMapping("/category/{category}")
    public ResponseEntity<?> getProductsByCategory(@PathVariable String category,
            @RequestParam(required = false) String branch) {
        try {
            return ResponseEntity.ok(productService.getByCategory(category, branch));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }

    @PostMapping("")
    public ResponseEntity<?> createProduct(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody ProductRequest request) {
        if (!isAdmin(authHeader))
            return forbidden();
        if (request.getName() == null || request.getName().trim().isEmpty())
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse("กรุณากรอกชื่อสินค้า"));

        try {
            if (changesOtherBranchStock(authHeader, null, request))
                return otherBranchStock();
            Long newId = productService.create(request);
            if (newId != null)
                return ResponseEntity.status(HttpStatus.CREATED)
                        .body(new SuccessResponse("เพิ่มสินค้าสำเร็จ", newId));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("ไม่สามารถเพิ่มสินค้าได้"));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateProduct(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @PathVariable Long id, @RequestBody ProductRequest request) {
        if (!isAdmin(authHeader))
            return forbidden();

        try {
            if (!productService.exists(id))
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("ไม่พบสินค้า"));
            if (changesOtherBranchStock(authHeader, id, request))
                return otherBranchStock();
            if (productService.update(id, request))
                return ResponseEntity.ok(new SuccessResponse("แก้ไขสินค้าสำเร็จ", id));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("ไม่สามารถแก้ไขสินค้าได้"));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteProduct(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @PathVariable Long id) {
        if (!isAdmin(authHeader))
            return forbidden();

        try {
            if (!productService.exists(id))
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("ไม่พบสินค้า"));
            if (productService.delete(id))
                return ResponseEntity.ok(new SuccessResponse("ลบสินค้าสำเร็จ"));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("ไม่สามารถลบสินค้าได้"));
        } catch (RuntimeException e) {
            return serverError(e);
        }
    }
}