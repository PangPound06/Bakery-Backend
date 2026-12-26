package com.app.my_project.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import com.app.my_project.common.GeoPoint;

/**
 * วางเส้นทางจากร้านไปบ้านลูกค้าด้วย A* ของเรา
 *
 * หาไม่ได้ = เส้นตรงไว้ก่อน แล้วเครื่องไรเดอร์คำนวณ A* มาแทน (DeliveryService.saveAstar)
 * บน server ทำเฉพาะระยะไม่เกิน {@link #MAX_ASTAR_METERS} — ไกลกว่านั้นข้อมูลถนนใหญ่เกินหน่วยความจำ ให้เครื่องไรเดอร์ทำ
 */
@Service
public class RoutePlanner {

    private static final Logger log = LoggerFactory.getLogger(RoutePlanner.class);

    static final double MAX_ASTAR_METERS = 15_000;
    /** ขอบเผื่อรอบสองจุด อย่างน้อย 1 กม. หรือ 30% ของระยะตรง */
    static final double MIN_MARGIN_METERS = 1_000;
    static final double MARGIN_RATIO = 0.3;

    public enum Source { ASTAR, STRAIGHT }

    /**
     * @param path  เส้นทางที่ใช้แสดง
     * @param astar ผล A* (ว่าง = ไม่ได้คำนวณ/ไปไม่ถึง)
     */
    public record Plan(List<GeoPoint> path, Source source, double meters,
            Optional<AStarRouter.Result> astar) {}

    private final OverpassClient overpass;

    public RoutePlanner(OverpassClient overpass) {
        this.overpass = overpass;
    }

    public Plan plan(GeoPoint origin, GeoPoint destination) {
        Optional<AStarRouter.Result> astar = astar(origin, destination);
        if (astar.isPresent()) {
            List<GeoPoint> path = withEnds(origin, astar.get().path(), destination);
            return new Plan(path, Source.ASTAR, RouteProgress.length(path), astar);
        }
        return new Plan(List.of(origin, destination), Source.STRAIGHT, origin.distanceTo(destination), astar);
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
            log.warn("A*: ดึงข้อมูลถนนไม่สำเร็จ ให้เครื่องไรเดอร์คำนวณแทน — {}", e.toString());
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
