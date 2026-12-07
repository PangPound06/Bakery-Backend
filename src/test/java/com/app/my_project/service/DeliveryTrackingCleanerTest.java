package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import com.app.my_project.repository.DeliveryTrackingRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** เก็บข้อมูลติดตาม: ส่งสำเร็จ 7 วัน · ค้างไม่ปิดงาน 30 วัน */
@ExtendWith(MockitoExtension.class)
class DeliveryTrackingCleanerTest {

    @Mock private DeliveryTrackingRepository repository;
    @InjectMocks private DeliveryTrackingCleaner cleaner;

    @Test
    @DisplayName("ลบที่ส่งสำเร็จก่อน 7 วัน และที่ค้างก่อน 30 วัน นับจากตอนนี้")
    void cleanup_usesRetentionWindows() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 31, 3, 27);
        when(repository.deleteCompletedBefore(LocalDateTime.of(2026, 12, 24, 3, 27))).thenReturn(5);
        when(repository.deleteStaleBefore(LocalDateTime.of(2026, 12, 1, 3, 27))).thenReturn(1);

        assertThat(cleaner.cleanup(now)).isEqualTo(6);
    }
}
