package com.app.my_project.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentTermsTest {

    @Test
    void parsesCreditDays() {
        assertThat(PaymentTerms.days("Net 15 วัน")).isEqualTo(15);
        assertThat(PaymentTerms.days("Net 45 วัน")).isEqualTo(45);
        assertThat(PaymentTerms.days("ชำระทันที")).isZero();
        assertThat(PaymentTerms.days(null)).isZero();
    }
}
