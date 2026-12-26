package com.app.my_project.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.app.my_project.common.ProductStock;
import com.app.my_project.models.ProductModel;
import com.app.my_project.models.ProductRequest;

/**
 * Data-access logic สำหรับสินค้า (แยกออกมาจาก ProductController)
 * รวม raw JDBC ทั้งหมดไว้ที่นี่ ทำให้ controller บางและทดสอบ unit ได้ง่าย
 * เมื่อเกิด SQLException จะ wrap เป็น RuntimeException เพื่อให้ชั้น controller
 * แปลงเป็น HTTP 500 ได้สม่ำเสมอ
 *
 * สต็อกแยกตามสาขา (BUSINESS_RULES.md ข้อ 16) — ทุกเมธอดที่อ่านรับ branch:
 * ไม่ส่ง = จำนวนที่ลูกค้าออนไลน์สั่งได้ในหนึ่ง order · "all" = ยอดรวม + แยกรายสาขา · id = ของสาขานั้น
 */
@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private static final String ALL_BRANCHES = "all";

    private final DataSource dataSource;
    private final StockService stockService;

    public ProductService(DataSource dataSource, StockService stockService) {
        this.dataSource = dataSource;
        this.stockService = stockService;
    }

    // ✅ SQL SELECT พื้นฐานที่ JOIN กับ tb_categories
    private static final String BASE_SELECT = "SELECT p.id, p.name, p.price, p.category_id, p.image, p.type, p.description, "
            +
            "%s AS \"stockQuantity\", p.\"isAvailable\", p.options, " +
            "c.slug AS cat_slug, c.name AS cat_name, c.icon AS cat_icon " +
            "FROM tb_products p " +
            "LEFT JOIN tb_categories c ON p.category_id = c.id ";

    private static String select(String branch) {
        return BASE_SELECT.formatted(ALL_BRANCHES.equalsIgnoreCase(branch)
                ? "p.\"stockQuantity\""
                : ProductStock.sellableSql(parseId(branch)));
    }

    private static Long parseId(String branch) {
        try {
            return branch == null || branch.isBlank() ? null : Long.valueOf(branch.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** เติมจำนวนรายสาขาให้สินค้าที่นับสต็อก (query เดียวทั้งรายการ) */
    private void attachBranchStocks(Connection conn, List<ProductModel> products) throws SQLException {
        Map<Long, List<ProductModel.BranchStock>> byProduct = new HashMap<>();
        String sql = "SELECT bs.product_id, bs.branch_id, b.name, bs.quantity FROM tb_branch_stock bs "
                + "JOIN tb_store_branch b ON b.id = bs.branch_id ORDER BY b.sort_order, b.id";
        try (PreparedStatement stmt = conn.prepareStatement(sql); ResultSet rs = stmt.executeQuery()) {
            while (rs.next())
                byProduct.computeIfAbsent(rs.getLong("product_id"), k -> new ArrayList<>())
                        .add(new ProductModel.BranchStock(rs.getLong("branch_id"), rs.getString("name"),
                                rs.getInt("quantity")));
        }
        products.forEach(p -> p.setBranchStocks(byProduct.getOrDefault(p.getId(), List.of())));
    }

    // ✅ Helper: สร้าง ProductModel จาก ResultSet
    private ProductModel mapProduct(ResultSet rs) throws SQLException {
        long stock = rs.getLong("stockQuantity");
        return new ProductModel(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getDouble("price"),
                rs.getString("cat_slug"),
                rs.getLong("category_id"),
                rs.getString("cat_name"),
                rs.getString("cat_icon"),
                rs.getString("image"),
                rs.getString("type"),
                rs.getString("description"),
                stock,
                rs.getBoolean("isAvailable") && stock > 0,
                rs.getString("options"));
    }

    public List<ProductModel> getAll(String branch) {
        String sql = select(branch) + "ORDER BY p.id ASC";
        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql);
                ResultSet rs = stmt.executeQuery()) {
            List<ProductModel> products = new ArrayList<>();
            while (rs.next())
                products.add(mapProduct(rs));
            if (ALL_BRANCHES.equalsIgnoreCase(branch))
                attachBranchStocks(conn, products);
            return products;
        } catch (SQLException e) {
            log.error("getAll error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    public Optional<ProductModel> getById(Long id, String branch) {
        String sql = select(branch) + "WHERE p.id = ?";
        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next())
                    return Optional.of(mapProduct(rs));
                return Optional.empty();
            }
        } catch (SQLException e) {
            log.error("getById error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    public List<ProductModel> getByCategory(String category, String branch) {
        String sql = select(branch) + "WHERE LOWER(c.slug) = LOWER(?) ORDER BY p.id ASC";
        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, category);
            try (ResultSet rs = stmt.executeQuery()) {
                List<ProductModel> products = new ArrayList<>();
                while (rs.next())
                    products.add(mapProduct(rs));
                return products;
            }
        } catch (SQLException e) {
            log.error("getByCategory error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    public boolean exists(Long id) {
        String sql = "SELECT id FROM tb_products WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            log.error("exists error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /** @return id ของสินค้าที่เพิ่ง insert, หรือ null ถ้าไม่สำเร็จ */
    public Long create(ProductRequest request) {
        Long id = insert(request);
        if (id != null)
            applyNewStock(id, request);
        return id;
    }

    private Long insert(ProductRequest request) {
        try (Connection conn = dataSource.getConnection()) {
            Long categoryId = resolveCategoryId(conn, request);
            String sql = "INSERT INTO tb_products (name, price, category, category_id, image, type, description, " +
                    "options, \"stockQuantity\", \"isAvailable\") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                bindProductParams(stmt, request, categoryId);
                boolean fresh = isFresh(request);
                stmt.setLong(9, fresh ? ProductStock.FRESH : 0L); // นับสต็อก: applyNewStock เติมให้หลังได้ id
                stmt.setBoolean(10, fresh);
                int affectedRows = stmt.executeUpdate();
                if (affectedRows > 0) {
                    try (ResultSet generatedKeys = stmt.getGeneratedKeys()) {
                        if (generatedKeys.next())
                            return generatedKeys.getLong(1);
                    }
                }
                return null;
            }
        } catch (SQLException e) {
            log.error("create error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    /** @return true ถ้ามีแถวถูกแก้ไข */
    public boolean update(Long id, ProductRequest request) {
        try (Connection conn = dataSource.getConnection()) {
            Long categoryId = resolveCategoryId(conn, request);
            String sql = "UPDATE tb_products SET name = ?, price = ?, category = ?, category_id = ?, " +
                    "image = ?, type = ?, description = ?, options = ? " +
                    "WHERE id = ?";
            try (PreparedStatement stmt = conn.prepareStatement(sql)) {
                bindProductParams(stmt, request, categoryId);
                stmt.setLong(9, id);
                if (stmt.executeUpdate() == 0)
                    return false;
            }
        } catch (SQLException e) {
            log.error("update error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
        applyChangedStock(id, request);
        return true;
    }

    private static boolean isFresh(ProductRequest r) {
        return r.getStockQuantity() != null && r.getStockQuantity() == ProductStock.FRESH;
    }

    private void applyNewStock(Long id, ProductRequest r) {
        if (isFresh(r))
            return;
        setBranchStocks(id, r);
        // ไม่ได้แยกสาขามา → เป็นของสาขาแรก
        if (r.getBranchStocks().isEmpty() && r.getStockQuantity() != null)
            stockService.setStock(null, id, r.getStockQuantity().intValue());
    }

    /** ไม่ส่ง stockQuantity มา = ไม่เปลี่ยนชนิดสต็อก */
    private void applyChangedStock(Long id, ProductRequest r) {
        if (isFresh(r)) {
            stockService.markFresh(id);
            return;
        }
        if (r.getStockQuantity() != null)
            stockService.markCounted(id);
        setBranchStocks(id, r);
    }

    private void setBranchStocks(Long id, ProductRequest r) {
        r.getBranchStocks().forEach(s -> stockService.setStock(s.branchId(), id, s.quantity() == null ? 0 : s.quantity()));
    }

    /** @return true ถ้ามีแถวถูกลบ */
    public boolean delete(Long id) {
        String sql = "DELETE FROM tb_products WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
                PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, id);
            boolean deleted = stmt.executeUpdate() > 0;
            if (deleted)
                stockService.forget(id);
            return deleted;
        } catch (SQLException e) {
            log.error("delete error", e);
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    // ── helpers ──────────────────────────────────────────────

    /** หา category_id จาก categoryId ตรงๆ หรือ lookup จาก slug */
    private Long resolveCategoryId(Connection conn, ProductRequest request) throws SQLException {
        Long categoryId = request.getCategoryId();
        if (categoryId == null && request.getCategory() != null) {
            String findCatSql = "SELECT id FROM tb_categories WHERE LOWER(slug) = LOWER(?)";
            try (PreparedStatement catStmt = conn.prepareStatement(findCatSql)) {
                catStmt.setString(1, request.getCategory());
                try (ResultSet catRs = catStmt.executeQuery()) {
                    if (catRs.next())
                        categoryId = catRs.getLong("id");
                }
            }
        }
        return categoryId;
    }

    /** bind พารามิเตอร์ 1..8 ตามลำดับคอลัมน์ (ใช้ร่วมกันทั้ง insert และ update) */
    private void bindProductParams(PreparedStatement stmt, ProductRequest r, Long categoryId) throws SQLException {
        stmt.setString(1, r.getName());
        stmt.setDouble(2, r.getPrice() != null ? r.getPrice() : 0.0);
        stmt.setString(3, r.getCategory() != null ? r.getCategory() : "other");
        if (categoryId != null)
            stmt.setLong(4, categoryId);
        else
            stmt.setNull(4, Types.BIGINT);
        stmt.setString(5, r.getImage() != null ? r.getImage() : "");
        stmt.setString(6, r.getType() != null ? r.getType() : "");
        stmt.setString(7, r.getDescription() != null ? r.getDescription() : "");
        stmt.setString(8, r.getOptions());
    }
}