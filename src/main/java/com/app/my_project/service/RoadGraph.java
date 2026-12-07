package com.app.my_project.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.app.my_project.common.GeoPoint;

/**
 * กราฟถนน: จุดตัด/จุดหักของถนน (node) เชื่อมกันด้วยเส้นถนน (edge) ที่มีน้ำหนักเป็นระยะทางจริง (เมตร)
 *
 * สร้างจากข้อมูล OpenStreetMap (ดู {@link OverpassClient}) — ถนนเดินรถทางเดียวมี edge ทิศเดียว
 */
public final class RoadGraph {

    /** ถนนช่วงหนึ่งจาก node ปัจจุบันไป node {@code to} */
    public record Edge(int to, double meters) {}

    private final List<GeoPoint> points = new ArrayList<>();
    private final List<List<Edge>> adjacency = new ArrayList<>();
    private final Map<Long, Integer> indexByOsmId = new HashMap<>();

    /** เพิ่ม node (ถ้ามี id นี้แล้วคืน index เดิม) */
    public int addNode(long osmId, GeoPoint point) {
        return indexByOsmId.computeIfAbsent(osmId, id -> {
            points.add(point);
            adjacency.add(new ArrayList<>());
            return points.size() - 1;
        });
    }

    /** ถนนช่วงระหว่างสอง node — forward = วิ่ง a→b ได้, backward = วิ่ง b→a ได้ */
    public void addRoad(long osmA, long osmB, boolean forward, boolean backward) {
        Integer a = indexByOsmId.get(osmA);
        Integer b = indexByOsmId.get(osmB);
        if (a == null || b == null || a.equals(b))
            return;
        double meters = points.get(a).distanceTo(points.get(b));
        if (forward)
            adjacency.get(a).add(new Edge(b, meters));
        if (backward)
            adjacency.get(b).add(new Edge(a, meters));
    }

    public int size() { return points.size(); }
    public GeoPoint point(int index) { return points.get(index); }
    public List<Edge> edgesFrom(int index) { return adjacency.get(index); }

    /** node ที่อยู่บนถนน (มีทางออก) ใกล้จุดนี้ที่สุด — -1 ถ้ากราฟว่าง */
    public int nearest(GeoPoint p) {
        int best = -1;
        double bestMeters = Double.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            if (adjacency.get(i).isEmpty())
                continue;
            double d = points.get(i).distanceTo(p);
            if (d < bestMeters) {
                bestMeters = d;
                best = i;
            }
        }
        return best;
    }
}
