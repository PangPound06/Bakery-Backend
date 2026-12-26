package com.app.my_project.service;

import com.app.my_project.service.StockService.Need;
import com.app.my_project.service.StockService.StockChange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** สต็อกแยกสาขา — รัน SQL จริงบน H2 (ยอดรวมใน tb_products ต้องตรงกับผลบวกของทุกสาขาเสมอ) */
class StockServiceTest {

    private static final long SIAM = 1, ARI = 2, CLOSED = 3;
    private static final long CAKE = 10, COFFEE = 11;

    private JdbcTemplate db;
    private StockService stock;

    @BeforeEach
    void setUp() {
        db = new JdbcTemplate(new SingleConnectionDataSource("jdbc:h2:mem:", "sa", "", true));
        db.execute("CREATE TABLE tb_store_branch (id BIGINT PRIMARY KEY, name VARCHAR(50), active BOOLEAN, sort_order INT)");
        db.execute("CREATE TABLE tb_products (id BIGINT PRIMARY KEY, image VARCHAR(50), "
                + "\"stockQuantity\" BIGINT, \"isAvailable\" BOOLEAN)");
        db.execute("CREATE TABLE tb_branch_stock (product_id BIGINT, branch_id BIGINT, quantity INT, "
                + "PRIMARY KEY (product_id, branch_id))");
        db.execute("INSERT INTO tb_store_branch VALUES (1,'สยาม',true,1),(2,'อารีย์',true,2),(3,'ปิดแล้ว',false,0)");
        db.execute("INSERT INTO tb_products VALUES (10,'cake.jpg',13,true),(11,null,9999,true)");
        db.execute("INSERT INTO tb_branch_stock VALUES (10,1,10),(10,2,3)");
        stock = new StockService(db);
    }

    private int at(long branch) {
        return db.queryForList("SELECT quantity FROM tb_branch_stock WHERE product_id = 10 AND branch_id = ?",
                Integer.class, branch).stream().findFirst().orElse(0);
    }

    private void assertTotal(long total) {
        assertThat(db.queryForObject("SELECT \"stockQuantity\" FROM tb_products WHERE id = 10", Long.class)).isEqualTo(total);
        assertThat(db.queryForObject("SELECT \"isAvailable\" FROM tb_products WHERE id = 10", Boolean.class))
                .isEqualTo(total > 0);
    }

    @Test
    @DisplayName("ขายสาขาหนึ่ง อีกสาขาไม่ลด · ยอดรวมตามผลบวก")
    void decrease_onlyThatBranch() {
        stock.decreaseStock(SIAM, CAKE, 8);
        assertThat(at(SIAM)).isEqualTo(2);
        assertThat(at(ARI)).isEqualTo(3);
        assertTotal(5);
    }

    @Test
    @DisplayName("ไม่ติดลบ · หมดทุกสาขา = ปิดขาย · คืนของแล้วเปิดขายใหม่")
    void neverNegative_andAvailability() {
        stock.decreaseStock(ARI, CAKE, 99);
        assertThat(at(ARI)).isZero();
        stock.decreaseStock(SIAM, CAKE, 10);
        assertTotal(0);

        stock.batchIncreaseStock(ARI, List.of(new StockChange(CAKE, 2)));
        assertThat(at(ARI)).isEqualTo(2);
        assertTotal(2);
    }

    @Test
    @DisplayName("สินค้าทำสดไม่ถูกแตะ")
    void fresh_untouched() {
        stock.decreaseStock(SIAM, COFFEE, 5);
        stock.setStock(SIAM, COFFEE, 5);
        assertThat(db.queryForObject("SELECT \"stockQuantity\" FROM tb_products WHERE id = 11", Long.class)).isEqualTo(9999);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM tb_branch_stock WHERE product_id = 11", Integer.class)).isZero();
    }

    @Test
    @DisplayName("order ไม่ระบุสาขา / สาขาถูกลบไปแล้ว → คืนเข้าสาขาแรกที่เปิดอยู่")
    void unknownBranch_usesFirstActive() {
        stock.increaseStock(null, CAKE, 1);
        stock.increaseStock(404L, CAKE, 1);
        assertThat(at(SIAM)).isEqualTo(12);
        assertTotal(15);
    }

    @Test
    @DisplayName("ร้านยังไม่มีสาขาเลย → ไม่ error (คืนของเกิดหลังคืนเงินแล้ว)")
    void noBranch_doesNotThrow() {
        db.update("DELETE FROM tb_store_branch");
        stock.increaseStock(null, CAKE, 1);
        assertTotal(13);
    }

    @Test
    @DisplayName("ย้ายของข้ามสาขา: ยอดรวมไม่เปลี่ยน")
    void transfer_keepsTotal() {
        stock.transfer(ARI, SIAM, List.of(new StockChange(CAKE, 2)));
        assertThat(at(ARI)).isEqualTo(5);
        assertThat(at(SIAM)).isEqualTo(8);
        assertTotal(13);
    }

    @Test
    @DisplayName("ตั้งจำนวน / สลับเป็นทำสดแล้วกลับมานับ")
    void setAndSwitchType() {
        stock.setStock(CLOSED, CAKE, 4);
        assertTotal(17);
        assertThat(stock.piecesAt(CLOSED)).isEqualTo(4);

        stock.markFresh(CAKE);
        assertThat(db.queryForObject("SELECT \"stockQuantity\" FROM tb_products WHERE id = 10", Long.class)).isEqualTo(9999);
        assertThat(stock.piecesAt(SIAM)).isZero();

        stock.markCounted(CAKE);
        assertTotal(0);
    }

    @Test
    @DisplayName("เช็กของ: รวมบรรทัดของสินค้าเดียวกัน · ทำสดไม่ขาด · ไม่รู้สาขา = สาขาที่เปิดและมีมากที่สุด")
    void shortages() {
        List<Need> needs = List.of(new Need(CAKE, "เค้ก", 2), new Need(CAKE, "เค้ก", 2), new Need(COFFEE, "กาแฟ", 50));
        assertThat(stock.shortages(SIAM, needs)).isEmpty();
        assertThat(stock.shortages(ARI, needs)).singleElement()
                .satisfies(s -> assertThat(s).hasToString("เค้ก (มี 3 ต้องการ 4 ชิ้น)"));

        stock.setStock(CLOSED, CAKE, 50);
        assertThat(stock.shortages(null, List.of(new Need(CAKE, "เค้ก", 10)))).isEmpty();
        assertThat(stock.shortages(null, List.of(new Need(CAKE, "เค้ก", 11)))).hasSize(1);
        assertThat(stock.shortages(SIAM, List.of())).isEmpty();
    }

    @Test
    @DisplayName("รูปสินค้า: มี → URL · ไม่มีสินค้า → null")
    void findImage() {
        assertThat(stock.findImage(CAKE)).isEqualTo("cake.jpg");
        assertThat(stock.findImage(999L)).isNull();
    }
}
