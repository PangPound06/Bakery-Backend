package com.app.my_project.controller;

import com.app.my_project.common.CurrentUser;
import com.app.my_project.entity.DineInOrderEntity;
import com.app.my_project.repository.OrderRepository;
import com.app.my_project.service.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * เริ่มจ่ายเงินออนไลน์ไม่ได้ ถ้ายังมีมื้อทานที่ร้านที่ไม่ได้เช็กบิล (BUSINESS_RULES ข้อ 6)
 */
@ExtendWith(MockitoExtension.class)
class CheckoutControllerOpenDineInTest {

    private static final String AUTH = "Bearer token";
    private static final String EMAIL = "user@example.com";

    @Mock private CurrentUser currentUser;
    @Mock private OrderRepository orderRepository;
    @Mock private OrderService orderService;
    @Mock private PricingService pricingService;
    @Mock private PaymentStateService paymentStateService;
    @Mock private StripeService stripeService;
    @Mock private StoreSettingService storeSettingService;
    @Mock private PaymentReconciler paymentReconciler;
    @Mock private PaymentStarter paymentStarter;
    @Mock private TransferSlipService transferSlipService;
    @Mock private ReceiveDetailsService receiveDetailsService;
    @Mock private ReceiveSlotService receiveSlotService;
    @Mock private StoreBranchService storeBranchService;
    @Mock private OrderCodeService orderCodeService;
    @Mock private DineInBillService dineInBillService;
    @Mock private BranchPicker branchPicker;
    @Mock private StockService stockService;
    @Mock private ReverseGeocoder reverseGeocoder;

    @InjectMocks private CheckoutController controller;

    @Test
    @DisplayName("มีบิลโต๊ะค้าง → 409 ก่อนคิดราคา/สร้าง order (ไม่แตะ stock หรือการจ่ายเงิน)")
    void openDineInMeal_blocksOnlineCheckout() {
        DineInOrderEntity round = new DineInOrderEntity();
        round.setTableNo("3");
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.of(EMAIL));
        when(dineInBillService.activeTableOrders(EMAIL, null)).thenReturn(List.of(round));

        ResponseEntity<?> r = controller.createIntent(Map.of("paymentMethod", "promptpay"), AUTH);

        assertThat(r.getStatusCode().value()).isEqualTo(409);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) r.getBody();
        assertThat(body).containsEntry("openDineIn", true);
        assertThat((String) body.get("error")).contains("โต๊ะ 3");
        verifyNoInteractions(receiveDetailsService, pricingService, paymentStateService, paymentStarter, orderService);
    }

    @Test
    @DisplayName("ไม่มีบิลโต๊ะค้าง → ผ่านไปตรวจข้อมูลการรับตามปกติ")
    void noOpenMeal_continuesToNormalChecks() {
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.of(EMAIL));
        when(dineInBillService.activeTableOrders(EMAIL, null)).thenReturn(List.of());
        when(receiveDetailsService.resolve(any()))
                .thenThrow(new ReceiveDetailsService.InvalidReceiveDetailsException("กรุณากรอกชื่อผู้รับ"));

        ResponseEntity<?> r = controller.createIntent(Map.of("paymentMethod", "promptpay"), AUTH);

        assertThat(r.getStatusCode().value()).isEqualTo(400);
        verify(receiveDetailsService).resolve(any());
        verifyNoInteractions(pricingService, paymentStarter);
    }

    @Test
    @DisplayName("ยังไม่เข้าสู่ระบบ → 401 ไม่ต้องเช็กบิลโต๊ะ")
    void notLoggedIn_unauthorizedFirst() {
        when(currentUser.customerEmail(AUTH)).thenReturn(Optional.empty());

        ResponseEntity<?> r = controller.createIntent(Map.of(), AUTH);

        assertThat(r.getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(dineInBillService);
    }
}
