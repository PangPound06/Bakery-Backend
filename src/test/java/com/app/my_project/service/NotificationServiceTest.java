package com.app.my_project.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import com.app.my_project.common.NotificationEvent;
import com.app.my_project.common.NotificationKind;
import com.app.my_project.entity.NotificationEntity;
import com.app.my_project.repository.NotificationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationRepository repository;
    @Mock private PlatformTransactionManager txManager;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(repository, txManager);
    }

    private static NotificationEvent event(String email) {
        return new NotificationEvent(email, NotificationKind.ORDER, "paid", 7L, "ORD7", "delivery");
    }

    @Test
    @DisplayName("บันทึกด้วย email ตัวพิมพ์เล็ก และยังไม่อ่าน")
    void record_saves() {
        service.record(event("Me@Example.com"));

        ArgumentCaptor<NotificationEntity> saved = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("me@example.com");
        assertThat(saved.getValue().getKind()).isEqualTo("order");
        assertThat(saved.getValue().isRead()).isFalse();
    }

    @Test
    @DisplayName("ไม่มี email (เช่น order หน้าร้าน) ไม่บันทึก")
    void record_noEmail_skipped() {
        service.record(event(" "));
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("บันทึกไม่สำเร็จ ห้ามโยน error กลับไปทำให้การจ่ายเงิน/อัปเดตออเดอร์ล้ม")
    void record_failure_swallowed() {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("db down"));
        assertThatCode(() -> service.record(event("me@example.com"))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("กดอ่าน: หาด้วย id + email เจ้าของเท่านั้น")
    void markRead_ownerScoped() {
        NotificationEntity n = NotificationEntity.from(event("me@example.com"), java.time.LocalDateTime.now());
        when(repository.findByIdAndEmail(5L, "me@example.com")).thenReturn(Optional.of(n));

        assertThat(service.markRead("ME@example.com", 5L)).isTrue();
        assertThat(n.isRead()).isTrue();
    }

    @Test
    void markRead_notFound() {
        when(repository.findByIdAndEmail(5L, "me@example.com")).thenReturn(Optional.empty());
        assertThat(service.markRead("me@example.com", 5L)).isFalse();
    }
}
