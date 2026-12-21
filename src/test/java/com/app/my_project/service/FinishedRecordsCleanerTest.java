package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import com.app.my_project.repository.DineInOrderItemRepository;
import com.app.my_project.repository.DineInOrderRepository;
import com.app.my_project.repository.TableReservationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/** ลบการจอง / รอบทานที่ร้านที่จบแล้วเกิน 24 ชั่วโมง — BUSINESS_RULES.md ข้อ 6 และ 11 */
@ExtendWith(MockitoExtension.class)
class FinishedRecordsCleanerTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 12, 7);
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 12, 20, 12, 7);

    @Mock private TableReservationRepository reservationRepository;
    @Mock private DineInOrderRepository dineInOrderRepository;
    @Mock private DineInOrderItemRepository dineInOrderItemRepository;
    @InjectMocks private FinishedRecordsCleaner cleaner;

    @Test
    @DisplayName("ลบเฉพาะการจองที่เสร็จสิ้น/ยกเลิก — รอยืนยันและยืนยันแล้วไม่อยู่ในเงื่อนไข")
    void reservationStatuses_onlyFinished() {
        assertThat(FinishedRecordsCleaner.FINISHED_RESERVATION_STATUSES)
                .containsExactlyInAnyOrder("completed", "cancelled")
                .doesNotContain("pending", "confirmed");
    }

    @Test
    @DisplayName("ตัดที่ 24 ชั่วโมงก่อนตอนนี้ และลบรายการอาหารก่อนตัวรอบ")
    void cleanup_cutoff24h_itemsBeforeRounds() {
        when(reservationRepository.deleteByStatusesFinishedBefore(List.of("completed", "cancelled"), CUTOFF)).thenReturn(2);
        when(dineInOrderItemRepository.deleteItemsOfFinishedBefore(CUTOFF)).thenReturn(7);
        when(dineInOrderRepository.deleteFinishedBefore(CUTOFF)).thenReturn(3);

        assertThat(cleaner.cleanup(NOW)).isEqualTo(5);

        InOrder order = inOrder(dineInOrderItemRepository, dineInOrderRepository);
        order.verify(dineInOrderItemRepository).deleteItemsOfFinishedBefore(CUTOFF);
        order.verify(dineInOrderRepository).deleteFinishedBefore(CUTOFF);
    }

    @Test
    @DisplayName("รอบที่ยังไม่จ่าย (ลูกค้ายังนั่งอยู่) ไม่อยู่ในเงื่อนไขลบ")
    void dineInCondition_requiresPaidBillOrCancelled() {
        assertThat(DineInOrderRepository.FINISHED_BEFORE)
                .contains("d.order_status = 'cancelled'")
                .contains("d.payment_status = 'paid'")
                .doesNotContain("'completed'");
    }
}
