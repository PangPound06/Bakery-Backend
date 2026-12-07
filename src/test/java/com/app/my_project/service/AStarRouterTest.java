package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.app.my_project.common.GeoPoint;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A* บนกราฟถนนจำลอง — ตรวจว่าได้เส้นทางสั้นที่สุดจริง เคารพถนนทางเดียว และตอบว่าไปไม่ถึงเมื่อถนนไม่เชื่อม
 *
 * พิกัดอยู่แถวกรุงเทพฯ ห่างกันทีละ 0.001 องศา (~110 ม.)
 */
class AStarRouterTest {

    private static GeoPoint at(double dx, double dy) {
        return new GeoPoint(13.75 + dy * 0.001, 100.50 + dx * 0.001);
    }

    /**
     *  A(1) ── B(2) ── C(3)        ทางบน A→B→C ตรง
     *  │                │
     *  D(4) ─────────── E(5)       ทางล่าง A→D→E→C อ้อม
     */
    private static RoadGraph grid() {
        RoadGraph g = new RoadGraph();
        g.addNode(1, at(0, 1));
        g.addNode(2, at(1, 1));
        g.addNode(3, at(2, 1));
        g.addNode(4, at(0, 0));
        g.addNode(5, at(2, 0));
        g.addRoad(1, 2, true, true);
        g.addRoad(2, 3, true, true);
        g.addRoad(1, 4, true, true);
        g.addRoad(4, 5, true, true);
        g.addRoad(5, 3, true, true);
        return g;
    }

    @Test
    @DisplayName("เลือกทางที่สั้นที่สุด (ทางบน) ไม่ใช่ทางอ้อม")
    void picksShortest() {
        RoadGraph g = grid();
        AStarRouter.Result r = AStarRouter.route(g, g.nearest(at(0, 1)), g.nearest(at(2, 1))).orElseThrow();

        assertThat(r.path()).containsExactly(at(0, 1), at(1, 1), at(2, 1));
        assertThat(r.meters()).isCloseTo(at(0, 1).distanceTo(at(2, 1)), org.assertj.core.data.Offset.offset(1.0));
    }

    @Test
    @DisplayName("ถนนทางเดียวสวนทางไม่ได้ → ต้องอ้อม")
    void respectsOneWay() {
        RoadGraph g = new RoadGraph();
        g.addNode(1, at(0, 1));
        g.addNode(2, at(1, 1));
        g.addNode(3, at(0, 0));
        g.addNode(4, at(1, 0));
        g.addRoad(2, 1, true, false); // ทางเดียว 2→1 เท่านั้น
        g.addRoad(1, 3, true, true);
        g.addRoad(3, 4, true, true);
        g.addRoad(4, 2, true, true);

        AStarRouter.Result r = AStarRouter.route(g, 0, 1).orElseThrow(); // จาก node1 ไป node2

        assertThat(r.path()).containsExactly(at(0, 1), at(0, 0), at(1, 0), at(1, 1));
    }

    @Test
    @DisplayName("ถนนไม่เชื่อมกัน → ไปไม่ถึง")
    void unreachable() {
        RoadGraph g = new RoadGraph();
        g.addNode(1, at(0, 0));
        g.addNode(2, at(1, 0));
        g.addNode(3, at(5, 5));
        g.addNode(4, at(6, 5));
        g.addRoad(1, 2, true, true);
        g.addRoad(3, 4, true, true);

        assertThat(AStarRouter.route(g, 0, 3)).isEmpty();
    }

    @Test
    @DisplayName("ต้นทาง = ปลายทาง → เส้นทางจุดเดียว ระยะ 0")
    void sameNode() {
        RoadGraph g = grid();
        AStarRouter.Result r = AStarRouter.route(g, 2, 2).orElseThrow();
        assertThat(r.path()).hasSize(1);
        assertThat(r.meters()).isZero();
    }
}
