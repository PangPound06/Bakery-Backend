package com.app.my_project.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Locale;
import com.app.my_project.common.GeoPoint;
import com.app.my_project.service.AStarRouter;
import com.app.my_project.service.OrsClient;
import com.app.my_project.service.RoutePlanner;

/**
 * การจัดส่งหนึ่งรายการ (หนึ่งแถวต่อ order): เส้นทางที่วางแผนไว้ + ตำแหน่งไรเดอร์ล่าสุด
 *
 * คอลัมน์สร้างจาก db/2026-12-delivery-tracking.sql (ddl-auto=none)
 */
@Entity
@Table(name = "tb_delivery_tracking")
public class DeliveryTrackingEntity {

    @Id
    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "origin_branch_id")
    private Long originBranchId;

    @Column(name = "origin_lat", nullable = false)
    private double originLat;

    @Column(name = "origin_lng", nullable = false)
    private double originLng;

    /** [[lat,lng], ...] */
    @Column(name = "route_json", columnDefinition = "TEXT")
    private String routeJson;

    @Column(name = "route_source", length = 20)
    private String routeSource;

    @Column(name = "route_distance_m")
    private Double routeDistanceM;

    @Column(name = "astar_distance_m")
    private Double astarDistanceM;

    @Column(name = "astar_nodes")
    private Integer astarNodes;

    @Column(name = "ors_distance_m")
    private Double orsDistanceM;

    @Column(name = "ors_duration_s")
    private Double orsDurationS;

    @Column(name = "rider_lat")
    private Double riderLat;

    @Column(name = "rider_lng")
    private Double riderLng;

    @Column(name = "rider_updated_at")
    private LocalDateTime riderUpdatedAt;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    protected DeliveryTrackingEntity() {}

    public DeliveryTrackingEntity(Long orderId, Long originBranchId, GeoPoint origin, LocalDateTime startedAt) {
        this.orderId = orderId;
        this.originBranchId = originBranchId;
        this.originLat = origin.lat();
        this.originLng = origin.lng();
        this.startedAt = startedAt;
    }

    public void applyPlan(String routeJson, RoutePlanner.Plan plan) {
        this.routeJson = routeJson;
        this.routeSource = plan.source().name().toLowerCase(Locale.ROOT);
        this.routeDistanceM = plan.meters();
        this.astarDistanceM = plan.astar().map(AStarRouter.Result::meters).orElse(null);
        this.astarNodes = plan.astar().map(AStarRouter.Result::expanded).orElse(null);
        this.orsDistanceM = plan.ors().map(OrsClient.OrsRoute::meters).orElse(null);
        this.orsDurationS = plan.ors().map(OrsClient.OrsRoute::seconds).orElse(null);
    }

    /** ผล A* ที่คำนวณในเครื่องไรเดอร์ (ตอน server ดึงข้อมูลถนนไม่ได้) — ผล ORS เดิมเก็บไว้เทียบ */
    public void applyAstar(String routeJson, double routeMeters, double roadMeters, int nodes) {
        this.routeJson = routeJson;
        this.routeSource = RoutePlanner.Source.ASTAR.name().toLowerCase(Locale.ROOT);
        this.routeDistanceM = routeMeters;
        this.astarDistanceM = roadMeters;
        this.astarNodes = nodes;
    }

    public void moveRider(GeoPoint at, LocalDateTime when) {
        this.riderLat = at.lat();
        this.riderLng = at.lng();
        this.riderUpdatedAt = when;
    }

    public void complete(LocalDateTime when) {
        if (completedAt == null)
            completedAt = when;
    }

    public GeoPoint origin() { return new GeoPoint(originLat, originLng); }
    public GeoPoint rider() { return GeoPoint.ofNullable(riderLat, riderLng); }
    public boolean isCompleted() { return completedAt != null; }

    public Long getOrderId() { return orderId; }
    public Long getOriginBranchId() { return originBranchId; }
    public String getRouteJson() { return routeJson; }
    public String getRouteSource() { return routeSource; }
    public Double getRouteDistanceM() { return routeDistanceM; }
    public Double getAstarDistanceM() { return astarDistanceM; }
    public Integer getAstarNodes() { return astarNodes; }
    public Double getOrsDistanceM() { return orsDistanceM; }
    public Double getOrsDurationS() { return orsDurationS; }
    public LocalDateTime getRiderUpdatedAt() { return riderUpdatedAt; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
}
