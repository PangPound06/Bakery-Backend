package com.app.my_project.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ItemNoteTest {

    @Test
    @DisplayName("ตัดช่องว่างหัวท้ายและรวมบรรทัดเป็นบรรทัดเดียว")
    void normalize_trimsAndJoinsLines() {
        assertThat(ItemNote.normalize("  ไม่หวาน\n  ใส่กล่อง  ")).isEqualTo("ไม่หวาน ใส่กล่อง");
    }

    @Test
    @DisplayName("ว่างหรือมีแต่ช่องว่าง = ไม่มีหมายเหตุ (null) — รวมแถวกับสินค้าที่ไม่มีหมายเหตุได้")
    void normalize_blankIsNull() {
        assertThat(ItemNote.normalize(null)).isNull();
        assertThat(ItemNote.normalize("   \n ")).isNull();
    }

    @Test
    @DisplayName("ยาวได้ 200 ตัวอักษรพอดี เกินจากนั้นถือว่ายาวเกิน")
    void tooLong_limitIs200() {
        assertThat(ItemNote.tooLong("ก".repeat(ItemNote.MAX_LENGTH))).isFalse();
        assertThat(ItemNote.tooLong("ก".repeat(ItemNote.MAX_LENGTH + 1))).isTrue();
        assertThat(ItemNote.tooLong(null)).isFalse();
    }
}
