package com.app.my_project.controller;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** ลูกค้าเห็น/แก้การแจ้งเตือนได้เฉพาะของตัวเอง — ไม่มี token หรือเป็นแอดมินได้ 401 */
@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    private static final String AUTH = "Bearer customer";

    @Mock private NotificationService service;
    @Mock private CurrentUser currentUser;

    private NotificationController controller;

    @BeforeEach
    void setUp() {
        controller = new NotificationController(service, currentUser);
    }

    @Test
    @DisplayName("ไม่ใช่ลูกค้าที่ login → 401 และไม่แตะข้อมูล")
    void notCustomer_401() {
        when(currentUser.customerEmail(any())).thenReturn(Optional.empty());

        assertThat(controller.list(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.markRead("Bearer admin", 1L).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.markAllRead(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("รายการ: ใช้ email จาก token เท่านั้น พร้อมจำนวนยังไม่อ่าน")
    void list_ownOnly() {
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.of("me@example.com"));
        when(service.latest("me@example.com")).thenReturn(List.of());
        when(service.unreadCount("me@example.com")).thenReturn(3L);

        Map<String, Object> body = controller.list(AUTH).getBody();

        assertThat(body).containsEntry("unread", 3L).containsEntry("notifications", List.of());
        verify(service).latest("me@example.com");
    }

    @Test
    @DisplayName("กดอ่านของคนอื่น (service หาไม่เจอในชื่อเรา) → 404")
    void markRead_notOwner_404() {
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.of("me@example.com"));
        when(service.markRead("me@example.com", 99L)).thenReturn(false);

        assertThat(controller.markRead(AUTH, 99L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        verify(service, never()).unreadCount(anyString());
    }

    @Test
    @DisplayName("อ่านทั้งหมด → เหลือ 0")
    void markAllRead() {
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.of("me@example.com"));

        assertThat(controller.markAllRead(AUTH).getBody()).containsEntry("unread", 0L);
        verify(service).markAllRead("me@example.com");
    }
}
