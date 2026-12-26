package com.app.my_project.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderBranchFilterTest {

    @Test
    @DisplayName("parse: ว่าง/all/ค่าแปลก = ทุกสาขา · none = ไม่ระบุ · ตัวเลข = สาขานั้น")
    void parse() {
        for (String all : new String[] { null, " ", "all", "abc" })
            assertThat(OrderBranchFilter.parse(all)).isEqualTo(OrderBranchFilter.ALL);
        assertThat(OrderBranchFilter.parse("none")).isEqualTo(OrderBranchFilter.UNASSIGNED);
        assertThat(OrderBranchFilter.parse(" 7 ")).isEqualTo(OrderBranchFilter.only(7L));
    }

    @Test
    @DisplayName("matches กับเงื่อนไข SQL ให้ผลตรงกันทั้ง 4 แบบ")
    void matchesAndSql() {
        assertThat(OrderBranchFilter.ALL.matches(1L)).isTrue();
        assertThat(OrderBranchFilter.ALL.matches(null)).isTrue();
        assertThat(OrderBranchFilter.ALL.sql("branch_id")).isEmpty();

        assertThat(OrderBranchFilter.UNASSIGNED.matches(1L)).isFalse();
        assertThat(OrderBranchFilter.UNASSIGNED.matches(null)).isTrue();
        assertThat(OrderBranchFilter.UNASSIGNED.sql("branch_id")).contains("branch_id IS NULL").doesNotContain("?");
        assertThat(OrderBranchFilter.UNASSIGNED.sqlArgs()).isEmpty();

        OrderBranchFilter one = OrderBranchFilter.only(1L);
        assertThat(one.matches(1L)).isTrue();
        assertThat(one.matches(2L)).isFalse();
        assertThat(one.matches(null)).isFalse();
        assertThat(one.sql("branch_id")).contains("branch_id = ?").doesNotContain("NULL");

        OrderBranchFilter staff = OrderBranchFilter.staffOf(1L);
        assertThat(staff.matches(null)).isTrue();
        assertThat(staff.matches(2L)).isFalse();
        assertThat(staff.sql("o.branch_id")).contains("(o.branch_id = ? OR o.branch_id IS NULL)");
        assertThat(staff.sqlArgs()).containsExactly(1L);
    }
}
