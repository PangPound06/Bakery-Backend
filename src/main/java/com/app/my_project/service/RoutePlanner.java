package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import com.app.my_project.common.GeoPoint;

/**
 * วางเส้นทางจากร้านไปบ้านลูกค้า — A* ของเราเป็นหลัก, OpenRouteService เป็นตัวเทียบ/สำรอง
 *
 * ลำดับที่ใช้แสดง: A* → ORS → เส้นตรง (ระบบติดตามยังใช้ได้แม้ทั้งสองแหล่งล่ม)
 * A* ทำเฉพาะระยะไม่เกิน {@link #MAX_ASTAR_METERS} — ไกลกว่านั้นข้อมูลถนนใหญ่เกินจะดึงมาคำนวณบน server
 */
@Service
public class RoutePlanner {

    private static final Logger log = LoggerFactory.getLogger(RoutePlanner.class);

    static final double MAX_ASTAR_METERS = 15_000;
    /** ขอบเผื่อรอบสองจุด อย่างน้อย 1 กม. หรือ 30% ของระยะตรง */
    static final double MIN_MARGIN_METERS = 1_000;
    static final double MARGIN_RATIO = 0.3;

    public enum Source { ASTAR, ORS, STRAIGHT }

    /**
     * @param path       เส้นทางที่ใช้แสดง
     * @param astar      ผล A* (ว่าง = ไม่ได้คำนวณ/ไปไม่ถึง)
     * @param ors        ผล ORS (ว่าง = ไม่มี key/เรียกไม่สำเร็จ)
     */
    public record Plan(List<GeoPoint> path, Source source, double meters,
            Optional<AStarRouter.Result> astar, Optional<OrsClient.OrsRoute> ors) {}

    private final OverpassClient overpass;
    private final OrsClient ors;

    public RoutePlanner(OverpassClient overpass, OrsClient ors) {
        this.overpass = overpass;
        this.ors = ors;
    }

    public Plan plan(GeoPoint origin, GeoPoint destination) {
        Optional<AStarRouter.Result> astar = astar(origin, destination);
        Optional<OrsClient.OrsRoute> orsRoute = orsRoute(origin, destination);

        if (astar.isPresent()) {
            List<GeoPoint> path = withEnds(origin, astar.get().path(), destination);
            return new Plan(path, Source.ASTAR, RouteProgress.length(path), astar, orsRoute);
        }
        if (orsRoute.isPresent())
            return new Plan(orsRoute.get().path(), Source.ORS, orsRoute.get().meters(), astar, orsRoute);
        List<GeoPoint> straight = List.of(origin, destination);
        return new Plan(straight, Source.STRAIGHT, origin.distanceTo(destination), astar, orsRoute);
    }

    private Optional<AStarRouter.Result> astar(GeoPoint origin, GeoPoint destination) {
        double straight = origin.distanceTo(destination);
        if (straight > MAX_ASTAR_METERS)
            return Optional.empty();
        try {
            double margin = Math.max(MIN_MARGIN_METERS, straight * MARGIN_RATIO);
            RoadGraph graph = overpass.fetchRoads(OverpassClient.Bounds.around(origin, destination, margin));
            return AStarRouter.route(graph, graph.nearest(origin), graph.nearest(destination));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("A*: ดึงข้อมูลถนนไม่สำเร็จ ใช้แหล่งสำรอง — {}", e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<OrsClient.OrsRoute> orsRoute(GeoPoint origin, GeoPoint destination) {
        try {
            return ors.route(origin, destination);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("OpenRouteService ไม่สำเร็จ — {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** เส้นทางบนถนนเริ่ม/จบที่ node ใกล้สุด — ต่อปลายให้ถึงร้านและบ้านลูกค้าจริง */
    private static List<GeoPoint> withEnds(GeoPoint origin, List<GeoPoint> road, GeoPoint destination) {
        List<GeoPoint> path = new ArrayList<>(road.size() + 2);
        path.add(origin);
        path.addAll(road);
        path.add(destination);
        return path;
    }
}
