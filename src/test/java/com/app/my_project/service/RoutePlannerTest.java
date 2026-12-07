package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import com.app.my_project.common.GeoPoint;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** ลำดับแหล่งเส้นทาง: A* → ORS → เส้นตรง (ระบบติดตามต้องใช้ได้แม้บริการภายนอกล่ม) */
@ExtendWith(MockitoExtension.class)
class RoutePlannerTest {

    @Mock private OverpassClient overpass;
    @Mock private OrsClient ors;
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
    @DisplayName("ดึงถนนได้ → ใช้ A* และยังเก็บผล ORS ไว้เทียบ")
    void astarFirst() throws Exception {
        when(overpass.fetchRoads(any())).thenReturn(straightRoad());
        when(ors.route(shop, home)).thenReturn(Optional.of(new OrsClient.OrsRoute(List.of(shop, home), 250, 60)));

        RoutePlanner.Plan plan = planner.plan(shop, home);

        assertThat(plan.source()).isEqualTo(RoutePlanner.Source.ASTAR);
        assertThat(plan.astar()).isPresent();
        assertThat(plan.ors()).isPresent();
        assertThat(plan.path().getFirst()).isEqualTo(shop);
        assertThat(plan.path().getLast()).isEqualTo(home);
    }

    @Test
    @DisplayName("Overpass ล่ม → ใช้ ORS")
    void fallbackToOrs() throws Exception {
        when(overpass.fetchRoads(any())).thenThrow(new IOException("down"));
        when(ors.route(shop, home)).thenReturn(Optional.of(new OrsClient.OrsRoute(List.of(shop, home), 250, 60)));

        assertThat(planner.plan(shop, home).source()).isEqualTo(RoutePlanner.Source.ORS);
    }

    @Test
    @DisplayName("ล่มทั้งคู่ → เส้นตรง ระบบไม่ล้ม")
    void fallbackToStraight() throws Exception {
        when(overpass.fetchRoads(any())).thenThrow(new IOException("down"));
        when(ors.route(shop, home)).thenReturn(Optional.empty());

        RoutePlanner.Plan plan = planner.plan(shop, home);

        assertThat(plan.source()).isEqualTo(RoutePlanner.Source.STRAIGHT);
        assertThat(plan.path()).containsExactly(shop, home);
    }

    @Test
    @DisplayName("ไกลเกิน 15 กม. ไม่ดึงข้อมูลถนนมาทำ A*")
    void farAway_skipsAstar() throws Exception {
        GeoPoint pattaya = new GeoPoint(12.93, 100.88);
        when(ors.route(shop, pattaya)).thenReturn(Optional.empty());

        planner.plan(shop, pattaya);

        verify(overpass, never()).fetchRoads(any());
    }
}
