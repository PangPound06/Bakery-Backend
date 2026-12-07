package com.app.my_project.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import com.app.my_project.common.GeoPoint;

/**
 * หาเส้นทางสั้นที่สุดบนกราฟถนนด้วยอัลกอริทึม A*
 *
 * f(n) = g(n) + h(n)
 *   g(n) = ระยะทางจริงตามถนนจากจุดเริ่มถึง n
 *   h(n) = ระยะเส้นตรง (haversine) จาก n ถึงปลายทาง — ไม่มีวันมากกว่าระยะจริงตามถนน (admissible)
 *          A* จึงได้เส้นทางสั้นที่สุดเสมอ แต่เปิดดู node น้อยกว่า Dijkstra เพราะมุ่งหน้าเข้าหาปลายทาง
 */
public final class AStarRouter {

    private AStarRouter() {}

    /**
     * @param path     จุดบนเส้นทางตามลำดับ (เริ่ม → ปลายทาง)
     * @param meters   ระยะทางรวมตามถนน
     * @param expanded จำนวน node ที่ถูกเปิดดู — ใช้เทียบประสิทธิภาพในรายงาน
     */
    public record Result(List<GeoPoint> path, double meters, int expanded) {}

    private record Open(int node, double f) {}

    /** ว่าง = ไปไม่ถึง (ถนนไม่เชื่อมกัน) */
    public static Optional<Result> route(RoadGraph graph, int start, int goal) {
        int n = graph.size();
        if (start < 0 || goal < 0 || start >= n || goal >= n)
            return Optional.empty();

        GeoPoint target = graph.point(goal);
        double[] g = new double[n];
        Arrays.fill(g, Double.POSITIVE_INFINITY);
        int[] cameFrom = new int[n];
        Arrays.fill(cameFrom, -1);
        boolean[] closed = new boolean[n];

        PriorityQueue<Open> open = new PriorityQueue<>((a, b) -> Double.compare(a.f(), b.f()));
        g[start] = 0;
        open.add(new Open(start, graph.point(start).distanceTo(target)));
        int expanded = 0;

        while (!open.isEmpty()) {
            int current = open.poll().node();
            if (closed[current])
                continue; // รายการเก่าที่ถูกแทนด้วยระยะที่สั้นกว่าแล้ว
            if (current == goal)
                return Optional.of(new Result(rebuild(graph, cameFrom, goal), g[goal], expanded));
            closed[current] = true;
            expanded++;

            for (RoadGraph.Edge e : graph.edgesFrom(current)) {
                if (closed[e.to()])
                    continue;
                double tentative = g[current] + e.meters();
                if (tentative < g[e.to()]) {
                    g[e.to()] = tentative;
                    cameFrom[e.to()] = current;
                    open.add(new Open(e.to(), tentative + graph.point(e.to()).distanceTo(target)));
                }
            }
        }
        return Optional.empty();
    }

    private static List<GeoPoint> rebuild(RoadGraph graph, int[] cameFrom, int goal) {
        List<GeoPoint> path = new ArrayList<>();
        for (int at = goal; at != -1; at = cameFrom[at])
            path.add(graph.point(at));
        Collections.reverse(path);
        return path;
    }
}
