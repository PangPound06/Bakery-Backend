package com.app.my_project.controller;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.entity.FavoriteEntity;
import com.app.my_project.repository.FavoriteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Test FavoriteController
 *
 * Focus:
 *  - เจ้าของรายการมาจาก token เท่านั้น ไม่มี token = 401 และไม่แตะฐานข้อมูล
 *  - toggle logic: ถ้ามีอยู่ → ลบ, ถ้าไม่มี → เพิ่ม
 *  - validation: missing required fields
 *  - error handling
 */
@ExtendWith(MockitoExtension.class)
class FavoriteControllerTest {

    private static final String CUSTOMER_1 = "Bearer customer-1";

    @Mock private FavoriteRepository favoriteRepository;
    @Mock private CurrentUser currentUser;

    @InjectMocks
    private FavoriteController controller;

    @BeforeEach
    void login() {
        lenient().when(currentUser.customerId(CUSTOMER_1)).thenReturn(Optional.of(1L));
    }

    private Map<String, Object> toggleRequest(Long productId) {
        Map<String, Object> req = new HashMap<>();
        req.put("productId", productId);
        req.put("productName", "ขนมเค้กช็อกโกแลต");
        req.put("productImage", "image.jpg");
        req.put("price", 150.0);
        req.put("category", "เค้ก");
        req.put("type", "cake");
        return req;
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("GET /api/favorites")
    class GetFavoritesTests {

        @Test
        @DisplayName("คืน list ของ favorite ของ user")
        void getFavorites_returnsListForUser() {
            FavoriteEntity fav = new FavoriteEntity();
            fav.setUserId(1L);
            fav.setProductId(10L);

            when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(1L))
                    .thenReturn(List.of(fav));

            ResponseEntity<?> response = controller.getFavorites(CUSTOMER_1);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).isEqualTo(List.of(fav));
            verify(favoriteRepository).findByUserIdOrderByCreatedAtDesc(1L);
        }

        @Test
        @DisplayName("user ไม่มี favorite → คืน list ว่าง")
        void getFavorites_emptyList() {
            when(favoriteRepository.findByUserIdOrderByCreatedAtDesc(1L))
                    .thenReturn(List.of());

            ResponseEntity<?> response = controller.getFavorites(CUSTOMER_1);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).isEqualTo(List.of());
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("POST /api/favorites/toggle")
    class ToggleFavoriteTests {

        @Test
        @DisplayName("✅ ยังไม่ favorite → เพิ่มใหม่ (action=added)")
        void toggle_notExists_addsAndReturnsAdded() {
            when(favoriteRepository.existsByUserIdAndProductId(1L, 10L)).thenReturn(false);

            ResponseEntity<?> response = controller.toggleFavorite(CUSTOMER_1, toggleRequest(10L));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            Map<String, Object> body = castBody(response);
            assertThat(body).containsEntry("action", "added");

            // ตรวจว่ามีการ save จริงพร้อม field ครบ
            ArgumentCaptor<FavoriteEntity> captor = ArgumentCaptor.forClass(FavoriteEntity.class);
            verify(favoriteRepository).save(captor.capture());
            FavoriteEntity saved = captor.getValue();
            assertThat(saved.getUserId()).isEqualTo(1L);
            assertThat(saved.getProductId()).isEqualTo(10L);
            assertThat(saved.getProductName()).isEqualTo("ขนมเค้กช็อกโกแลต");
            assertThat(saved.getPrice()).isEqualTo(150.0);

            // ไม่ได้เรียก delete
            verify(favoriteRepository, never()).deleteByUserIdAndProductId(any(), any());
        }

        @Test
        @DisplayName("✅ มี favorite อยู่แล้ว → ลบออก (action=removed)")
        void toggle_alreadyExists_removesAndReturnsRemoved() {
            when(favoriteRepository.existsByUserIdAndProductId(1L, 10L)).thenReturn(true);

            ResponseEntity<?> response = controller.toggleFavorite(CUSTOMER_1, toggleRequest(10L));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(castBody(response)).containsEntry("action", "removed");

            verify(favoriteRepository).deleteByUserIdAndProductId(1L, 10L);
            verify(favoriteRepository, never()).save(any());
        }

        @Test
        @DisplayName("ใส่ userId ของคนอื่นมาใน body → ไม่สนใจ ใช้คนใน token")
        void toggle_ignoresUserIdInBody() {
            Map<String, Object> req = toggleRequest(10L);
            req.put("userId", 99L);

            controller.toggleFavorite(CUSTOMER_1, req);

            ArgumentCaptor<FavoriteEntity> captor = ArgumentCaptor.forClass(FavoriteEntity.class);
            verify(favoriteRepository).save(captor.capture());
            assertThat(captor.getValue().getUserId()).isEqualTo(1L);
        }

        @Test
        @DisplayName("Missing productId → 400")
        void toggle_missingProductId_returns400() {
            Map<String, Object> req = new HashMap<>();

            ResponseEntity<?> response = controller.toggleFavorite(CUSTOMER_1, req);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            verify(favoriteRepository, never()).save(any());
        }

        @Test
        @DisplayName("Price ไม่ใช่ตัวเลข → 400 (NumberFormatException ถูก catch)")
        void toggle_invalidPrice_returns400() {
            when(favoriteRepository.existsByUserIdAndProductId(1L, 10L)).thenReturn(false);

            Map<String, Object> req = toggleRequest(10L);
            req.put("price", "abc"); // ไม่ใช่ตัวเลข

            ResponseEntity<?> response = controller.toggleFavorite(CUSTOMER_1, req);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("GET /api/favorites/check/{productId}")
    class CheckFavoriteTests {

        @Test
        @DisplayName("เป็น favorite → isFavorite=true")
        void check_exists_returnsTrue() {
            when(favoriteRepository.existsByUserIdAndProductId(1L, 10L)).thenReturn(true);

            ResponseEntity<?> response = controller.checkFavorite(CUSTOMER_1, 10L);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(castBody(response)).containsEntry("isFavorite", true);
        }

        @Test
        @DisplayName("ไม่ใช่ favorite → isFavorite=false")
        void check_notExists_returnsFalse() {
            when(favoriteRepository.existsByUserIdAndProductId(1L, 10L)).thenReturn(false);

            ResponseEntity<?> response = controller.checkFavorite(CUSTOMER_1, 10L);

            assertThat(castBody(response)).containsEntry("isFavorite", false);
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Nested
    @DisplayName("DELETE /api/favorites/{productId}")
    class RemoveFavoriteTests {

        @Test
        @DisplayName("ลบสำเร็จ → 200")
        void remove_success_returns200() {
            doNothing().when(favoriteRepository).deleteByUserIdAndProductId(1L, 10L);

            ResponseEntity<?> response = controller.removeFavorite(CUSTOMER_1, 10L);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            verify(favoriteRepository).deleteByUserIdAndProductId(1L, 10L);
        }

        @Test
        @DisplayName("Repository throw exception → 400")
        void remove_repoThrows_returns400() {
            doThrow(new RuntimeException("DB error"))
                    .when(favoriteRepository).deleteByUserIdAndProductId(any(), any());

            ResponseEntity<?> response = controller.removeFavorite(CUSTOMER_1, 10L);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    // ═════════════════════════════════════════════════════════════════
    @Test
    @DisplayName("ไม่ใช่ลูกค้าที่ login อยู่ → 401 ทุก endpoint และไม่แตะฐานข้อมูล")
    void notCustomer_returns401() {
        when(currentUser.customerId(null)).thenReturn(Optional.empty());

        List<ResponseEntity<?>> responses = List.of(
                controller.getFavorites(null),
                controller.toggleFavorite(null, toggleRequest(10L)),
                controller.checkFavorite(null, 10L),
                controller.removeFavorite(null, 10L));

        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(favoriteRepository);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castBody(ResponseEntity<?> response) {
        return (Map<String, Object>) response.getBody();
    }
}