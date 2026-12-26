package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.List;
import com.app.my_project.common.GeoPoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A* บน server → หาไม่ได้ใช้เส้นตรง (ระบบติดตามต้องใช้ได้แม้บริการภายนอกล่ม) */
@ExtendWith(MockitoExtension.class)
class RoutePlannerTest {

    @Mock private OverpassClient overpass;
    @InjectMocks private RoutePlanner planner;

    private final GeoPoint shop = new GeoPoint(13.750, 100.500);
    private final GeoPoint home = new GeoPoint(13.752, 100.500);

    private RoadGraph straightRoad() {
        RoadGraph g = new RoadGraph();
        g.addNode(1, shop);
        g.addNode(2, new GeoPoint(13.751, 100.500));
        g.addNode(3, home);
        g.addRoad(1, 2, true, true);
        g.addRoad(2, 3, true, true);
        return g;
    }

    @Test
    @DisplayName("ดึงข้อมูลถนนได้ → ใช้เส้น A* ต่อปลายถึงร้านและบ้าน")
    void astarFirst() throws Exception {
        when(overpass.fetchRoads(any())).thenReturn(straightRoad());

        RoutePlanner.Plan plan = planner.plan(shop, home);

        assertThat(plan.source()).isEqualTo(RoutePlanner.Source.ASTAR);
        assertThat(plan.astar()).isPresent();
        assertThat(plan.path().getFirst()).isEqualTo(shop);
        assertThat(plan.path().getLast()).isEqualTo(home);
    }

    @Test
    @DisplayName("Overpass ล่ม → เส้นตรง ระบบไม่ล้ม")
    void fallbackToStraight() throws Exception {
        when(overpass.fetchRoads(any())).thenThrow(new IOException("down"));

        RoutePlanner.Plan plan = planner.plan(shop, home);

        assertThat(plan.source()).isEqualTo(RoutePlanner.Source.STRAIGHT);
        assertThat(plan.path()).containsExactly(shop, home);
        assertThat(plan.astar()).isEmpty();
    }

    @Test
    @DisplayName("ไกลเกิน 15 กม. server ไม่ดึงข้อมูลถนน (เครื่องไรเดอร์คำนวณแทน)")
    void farAway_skipsAstar() throws Exception {
        assertThat(planner.plan(shop, new GeoPoint(12.93, 100.88)).source()).isEqualTo(RoutePlanner.Source.STRAIGHT);

        verify(overpass, never()).fetchRoads(any());
    }
}
