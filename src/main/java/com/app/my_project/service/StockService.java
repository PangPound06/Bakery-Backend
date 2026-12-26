package com.app.my_project.service;

import com.app.my_project.common.ProductStock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * StockService — สต็อกของแต่ละสาขา (tb_branch_stock) ทุกจุดที่ตัด/คืนของต้องผ่านคลาสนี้ (BUSINESS_RULES.md ข้อ 16)
 *
 * ═══ ลำดับในทุกการแก้ ═══
 * 1. ล็อกแถวสินค้าใน tb_products (FOR UPDATE) — สองสาขาขายพร้อมกัน ยอดรวมจะไม่เพี้ยน
 * 2. แก้จำนวนของสาขา
 * 3. เขียนยอดรวมทุกสาขากลับไปที่ tb_products."stockQuantity" + isAvailable
 *
 * สินค้าทำสด (9999) ไม่นับสต็อก ทุกเมธอดข้ามให้เอง
 * branchId ที่เป็น null หรือสาขาที่ถูกลบไปแล้ว (order เก่า) ใช้สาขาแรกของร้าน
 *
 * ใช้ JdbcTemplate เพราะคอลัมน์ camelCase ของ tb_products มีปัญหากับ naming strategy ของ Hibernate
 */
@Service
public class StockService {

    private static final Logger log = LoggerFactory.getLogger(StockService.class);

    private final JdbcTemplate jdbcTemplate;

    public StockService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** จำนวน "ชิ้น" ของสินค้าหนึ่งตัว */
    public record StockChange(Long productId, int quantity) {
    }

    /** ของที่ต้องใช้ — quantity เป็น "ชิ้น" */
    public record Need(Long productId, String productName, int quantity) {
    }

    /** ของที่สาขานั้นมีไม่พอ */
    public record Shortage(String productName, int needed, int available) {
        @Override
        public String toString() {
            return productName + " (มี " + available + " ต้องการ " + needed + " ชิ้น)";
        }
    }

    // ═════════════════════════════════════════════════════════════════
    // ตัด / คืน
    // ═════════════════════════════════════════════════════════════════

    /** ตัดของจากสาขา (ไม่ติดลบ) */
    @Transactional
    public void decreaseStock(Long branchId, Long productId, int quantity) {
        change(branchId, productId, -quantity);
    }

    /** คืนของให้สาขา */
    @Transactional
    public void increaseStock(Long branchId, Long productId, int quantity) {
        change(branchId, productId, quantity);
    }

    /** คืนของหลายรายการ (ยกเลิก order) — เรียงตามรหัสสินค้าเพื่อไม่ให้สอง order ล็อกไขว้กัน */
    @Transactional
    public void batchIncreaseStock(Long branchId, List<StockChange> items) {
        if (items == null)
            return;
        items.stream().sorted(Comparator.comparing(StockChange::productId))
                .forEach(i -> change(branchId, i.productId(), i.quantity()));
    }

    /** ย้ายของที่จองไว้ของ order จากสาขาหนึ่งไปอีกสาขา */
    @Transactional
    public void transfer(Long fromBranchId, Long toBranchId, List<StockChange> items) {
        items.stream().sorted(Comparator.comparing(StockChange::productId)).forEach(i -> {
            change(fromBranchId, i.productId(), i.quantity());
            change(toBranchId, i.productId(), -i.quantity());
        });
    }

    /** ตั้งจำนวนของสาขาเป็นค่านี้ (หน้าจัดการสินค้า) */
    @Transactional
    public void setStock(Long branchId, Long productId, int quantity) {
        if (isCounted(productId)) {
            write(resolveBranch(branchId).orElseThrow(() -> new IllegalStateException(
                    "ยังไม่มีสาขาในระบบ เพิ่มสาขาที่หน้า Manage Branches ก่อน")), productId, quantity);
            syncTotal(productId);
        }
    }

    /** เปลี่ยนเป็นสินค้าทำสด — เลิกนับสต็อกทุกสาขา */
    @Transactional
    public void markFresh(Long productId) {
        jdbcTemplate.update("DELETE FROM tb_branch_stock WHERE product_id = ?", productId);
        jdbcTemplate.update("UPDATE tb_products SET \"stockQuantity\" = ?, \"isAvailable\" = true WHERE id = ?",
                ProductStock.FRESH, productId);
    }

    /** เลิกเป็นสินค้าทำสด — เริ่มนับสต็อกจากของที่มีในแต่ละสาขา (ยังไม่กรอก = 0) */
    @Transactional
    public void markCounted(Long productId) {
        jdbcTemplate.update("UPDATE tb_products SET \"stockQuantity\" = 0 WHERE id = ? AND \"stockQuantity\" = ?",
                productId, ProductStock.FRESH);
        syncTotal(productId);
    }

    /** สินค้าถูกลบ — ลบสต็อกทุกสาขาตาม */
    @Transactional
    public void forget(Long productId) {
        jdbcTemplate.update("DELETE FROM tb_branch_stock WHERE product_id = ?", productId);
    }

    private void change(Long branchId, Long productId, int delta) {
        if (productId == null || delta == 0 || !isCounted(productId))
            return;
        resolveBranch(branchId).ifPresentOrElse(branch -> {
            write(branch, productId, quantityAt(branch, productId) + delta);
            syncTotal(productId);
            // ไม่ throw — การคืนของเกิดหลังคืนเงินไปแล้ว ห้ามทำให้ขั้นตอนนั้นล้ม
        }, () -> log.warn("ร้านยังไม่มีสาขา ไม่ได้ปรับสต็อกสินค้า {} ({})", productId, delta));
    }

    /** ล็อกแถวสินค้าไว้จนจบ transaction — false = ทำสด หรือไม่มีสินค้านี้แล้ว */
    private boolean isCounted(Long productId) {
        List<Long> rows = jdbcTemplate.queryForList(
                "SELECT \"stockQuantity\" FROM tb_products WHERE id = ? FOR UPDATE", Long.class, productId);
        return !rows.isEmpty() && !Long.valueOf(ProductStock.FRESH).equals(rows.get(0));
    }

    private int quantityAt(Long branchId, Long productId) {
        return jdbcTemplate.queryForList(
                "SELECT quantity FROM tb_branch_stock WHERE product_id = ? AND branch_id = ?",
                Integer.class, productId, branchId).stream().findFirst().orElse(0);
    }

    private void write(Long branchId, Long productId, int quantity) {
        int value = Math.clamp(quantity, 0, ProductStock.MAX_COUNTED);
        int updated = jdbcTemplate.update(
                "UPDATE tb_branch_stock SET quantity = ? WHERE product_id = ? AND branch_id = ?",
                value, productId, branchId);
        if (updated == 0)
            jdbcTemplate.update("INSERT INTO tb_branch_stock (product_id, branch_id, quantity) VALUES (?, ?, ?)",
                    productId, branchId, value);
    }

    private void syncTotal(Long productId) {
        Integer sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM tb_branch_stock WHERE product_id = ?", Integer.class, productId);
        int total = Math.min(sum == null ? 0 : sum, ProductStock.MAX_COUNTED);
        jdbcTemplate.update("UPDATE tb_products SET \"stockQuantity\" = ?, \"isAvailable\" = ? WHERE id = ?",
                total, total > 0, productId);
    }

    /** สาขานี้ถ้ายังมีอยู่ ไม่งั้นสาขาแรกของร้าน (ลำดับเดียวกับ db/2026-12-branch-stock-and-tables.sql) */
    private Optional<Long> resolveBranch(Long branchId) {
        return jdbcTemplate.queryForList(
                "SELECT id FROM tb_store_branch "
                        + "ORDER BY CASE WHEN id = ? THEN 0 ELSE 1 END, active DESC, sort_order, id LIMIT 1",
                Long.class, branchId == null ? -1L : branchId).stream().findFirst();
    }

    // ═════════════════════════════════════════════════════════════════
    // อ่าน
    // ═════════════════════════════════════════════════════════════════

    /** ของที่สาขานี้มีไม่พอ — ว่าง = มีครบ (รวมจำนวนของสินค้าเดียวกันที่อยู่คนละบรรทัดให้แล้ว) */
    public List<Shortage> shortages(Long branchId, List<Need> needs) {
        Map<Long, Need> byProduct = new LinkedHashMap<>();
        for (Need n : needs)
            byProduct.merge(n.productId(), n,
                    (a, b) -> new Need(a.productId(), a.productName(), a.quantity() + b.quantity()));
        if (byProduct.isEmpty())
            return List.of();

        String marks = String.join(",", java.util.Collections.nCopies(byProduct.size(), "?"));
        Map<Long, Integer> available = new HashMap<>();
        jdbcTemplate.queryForList("SELECT p.id AS id, " + ProductStock.sellableSql(branchId) + " AS qty "
                + "FROM tb_products p WHERE p.id IN (" + marks + ")", byProduct.keySet().toArray())
                .forEach(row -> available.put(((Number) row.get("id")).longValue(),
                        ((Number) row.get("qty")).intValue()));

        List<Shortage> result = new ArrayList<>();
        byProduct.forEach((id, need) -> {
            int have = available.getOrDefault(id, 0);
            if (have != ProductStock.FRESH && have < need.quantity())
                result.add(new Shortage(need.productName(), need.quantity(), have));
        });
        return result;
    }

    /** จำนวนชิ้นทั้งหมดที่ยังเหลืออยู่ในสาขา */
    public int piecesAt(Long branchId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM tb_branch_stock WHERE branch_id = ?", Integer.class, branchId);
        return n == null ? 0 : n;
    }

    /**
     * ดึง image ของ product (ใช้ใน getOrderById เมื่อ order_item.image == null)
     *
     * @return image URL หรือ null ถ้าไม่พบ
     */
    public String findImage(Long productId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT image FROM tb_products WHERE id = ?",
                    String.class,
                    productId);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            return null;
        } catch (Exception e) {
            log.warn("Failed to fetch image for productId={}", productId, e);
            return null;
        }
    }
}
