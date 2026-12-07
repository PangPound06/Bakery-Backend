package com.app.my_project.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import com.app.my_project.entity.PurchaseOrderEntity;
import com.app.my_project.service.PurchaseOrderCsv;
import com.app.my_project.service.PurchaseOrderService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderControllerTest {

    @Mock private PurchaseOrderService service;
    @InjectMocks private PurchaseOrderController controller;

    @Test
    @DisplayName("ผลลัพธ์ของ service → HTTP status")
    void respondMapsOutcomes() {
        assertThat(PurchaseOrderController.respond(PurchaseOrderService.Result.ok(new PurchaseOrderEntity())).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(PurchaseOrderController.respond(PurchaseOrderService.Result.of(PurchaseOrderService.Outcome.NOT_FOUND)).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(PurchaseOrderController.respond(PurchaseOrderService.Result.of(PurchaseOrderService.Outcome.INVALID)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(PurchaseOrderController.respond(PurchaseOrderService.Result.of(PurchaseOrderService.Outcome.LOCKED)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("ช่วงวันที่กลับหัว → 400 ไม่ query")
    void badRange() {
        LocalDate later = LocalDate.of(2026, 12, 31);
        LocalDate earlier = LocalDate.of(2026, 12, 1);

        assertThat(controller.report(later, earlier).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.export(later, earlier).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("export → CSV พร้อมชื่อไฟล์ตามช่วงวันที่")
    void exportCsv() {
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 31);
        when(service.orderedBetween(from, to)).thenReturn(List.of());
        when(service.categoriesById()).thenReturn(Map.of());

        var res = controller.export(from, to);

        assertThat(res.getHeaders().getContentType().toString()).startsWith("text/csv");
        assertThat(res.getHeaders().getFirst("Content-Disposition"))
                .contains("purchase-orders_2026-12-01_2026-12-31.csv");
        assertThat(res.getBody()).startsWith(PurchaseOrderCsv.BOM);
    }
}
