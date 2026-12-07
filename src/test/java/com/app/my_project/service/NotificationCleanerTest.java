package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import com.app.my_project.repository.NotificationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** เก็บการแจ้งเตือน: อ่านแล้ว 7 วัน · ทุกรายการไม่เกิน 30 วัน */
@ExtendWith(MockitoExtension.class)
class NotificationCleanerTest {

    @Mock private NotificationRepository repository;
    @InjectMocks private NotificationCleaner cleaner;

    @Test
    @DisplayName("ลบที่อ่านแล้วก่อน 7 วัน และทุกรายการก่อน 30 วัน นับจากตอนนี้")
    void cleanup_usesRetentionWindows() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 31, 3, 17);
        when(repository.deleteReadBefore(now.minusDays(7))).thenReturn(4);
        when(repository.deleteCreatedBefore(now.minusDays(30))).thenReturn(2);

        assertThat(cleaner.cleanup(now)).isEqualTo(6);
        verify(repository).deleteReadBefore(LocalDateTime.of(2026, 12, 24, 3, 17));
        verify(repository).deleteCreatedBefore(LocalDateTime.of(2026, 12, 1, 3, 17));
    }
}
