package com.app.my_project.controller;

import com.app.my_project.common.ApiResponse;
import com.app.my_project.common.CurrentUser;
import com.app.my_project.entity.FavoriteEntity;
import com.app.my_project.repository.FavoriteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.function.Function;

/**
 * รายการโปรดของลูกค้าที่ login อยู่
 *
 * เจ้าของรายการมาจาก JWT เท่านั้น — ห้ามรับ userId จาก URL หรือ body
 * (id เรียงกัน เดาได้ ใครก็ดู/แก้รายการของคนอื่นได้)
 */
@RestController
@RequestMapping("/api/favorites")
public class FavoriteController {

    private static final Logger log = LoggerFactory.getLogger(FavoriteController.class);

    private final FavoriteRepository favoriteRepository;
    private final CurrentUser currentUser;

    public FavoriteController(FavoriteRepository favoriteRepository, CurrentUser currentUser) {
        this.favoriteRepository = favoriteRepository;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<?> getFavorites(
            @RequestHeader(value = "Authorization", required = false) String authHeader) {
        return asCustomer(authHeader,
                userId -> ResponseEntity.ok(favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId)));
    }

    @PostMapping("/toggle")
    @Transactional
    public ResponseEntity<?> toggleFavorite(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestBody Map<String, Object> request) {
        return asCustomer(authHeader, userId -> toggle(userId, request));
    }

    @GetMapping("/check/{productId}")
    public ResponseEntity<?> checkFavorite(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @PathVariable Long productId) {
        return asCustomer(authHeader, userId -> ResponseEntity.ok(Map.of(
                "isFavorite", favoriteRepository.existsByUserIdAndProductId(userId, productId))));
    }

    @DeleteMapping("/{productId}")
    @Transactional
    public ResponseEntity<?> removeFavorite(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @PathVariable Long productId) {
        return asCustomer(authHeader, userId -> {
            try {
                favoriteRepository.deleteByUserIdAndProductId(userId, productId);
                return ApiResponse.ok("ลบออกจากรายการโปรดแล้ว");
            } catch (Exception e) {
                log.error("Failed to remove favorite userId={} productId={}", userId, productId, e);
                return ApiResponse.badRequest("เกิดข้อผิดพลาด");
            }
        });
    }

    private ResponseEntity<?> toggle(Long userId, Map<String, Object> request) {
        try {
            Long productId = Long.parseLong(request.get("productId").toString());

            if (favoriteRepository.existsByUserIdAndProductId(userId, productId)) {
                favoriteRepository.deleteByUserIdAndProductId(userId, productId);
                return ApiResponse.ok("ลบออกจากรายการโปรดแล้ว", Map.of("action", "removed"));
            }

            FavoriteEntity favorite = new FavoriteEntity();
            favorite.setUserId(userId);
            favorite.setProductId(productId);
            favorite.setProductName((String) request.get("productName"));
            favorite.setProductImage((String) request.get("productImage"));
            favorite.setPrice(Double.parseDouble(request.get("price").toString()));
            favorite.setCategory((String) request.get("category"));
            favorite.setType((String) request.get("type"));
            favoriteRepository.save(favorite);

            return ApiResponse.ok("เพิ่มเข้ารายการโปรดแล้ว", Map.of("action", "added"));
        } catch (Exception e) {
            log.error("Failed to toggle favorite userId={}", userId, e);
            return ApiResponse.badRequest("เกิดข้อผิดพลาด");
        }
    }

    /** ต้องเป็นลูกค้าที่ login อยู่ — ไม่มี token, token แอดมิน หรือบัญชีถูกลบแล้ว ได้ 401 */
    private ResponseEntity<?> asCustomer(String authHeader, Function<Long, ResponseEntity<?>> action) {
        Long userId = currentUser.customerId(authHeader).orElse(null);
        return userId == null ? ApiResponse.unauthorized() : action.apply(userId);
    }
}
