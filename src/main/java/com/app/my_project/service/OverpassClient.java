package com.app.my_project.service;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import com.app.my_project.common.GeoPoint;

/**
 * ดึงถนนจาก OpenStreetMap (Overpass API — ฟรี ไม่ต้องมี key) ในกรอบสี่เหลี่ยม แล้วสร้างเป็น {@link RoadGraph}
 *
 * เอาเฉพาะถนนที่มอเตอร์ไซค์วิ่งได้ (ไม่เอาทางด่วน/ถนนที่ห้ามมอเตอร์ไซค์/ทางเดินเท้า/ทางจักรยาน) และเคารพถนนเดินรถทางเดียว
 */
@Component
public class OverpassClient {

    private static final String ENDPOINT = "https://overpass-api.de/api/interpreter";
    private static final Duration TIMEOUT = Duration.ofSeconds(25);
    /** Overpass ขอให้ระบุตัวตนผู้เรียก (นโยบายการใช้งาน) */
    static final String USER_AGENT = "PoundBakery-delivery-tracking/1.0";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final Set<String> DRIVABLE = Set.of(
            "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
            "living_street", "service", "trunk_link", "primary_link", "secondary_link", "tertiary_link");
    /** ตัดถนนที่ติดป้ายห้ามมอเตอร์ไซค์ (เช่น ช่องทางหลักวิภาวดีฯ, สะพานพระราม 8) */
    private static final String MOTORCYCLE_ALLOWED = "[\"motorcycle\"!=\"no\"][\"motorroad\"!=\"yes\"]";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /** กรอบพื้นที่ (องศา) */
    public record Bounds(double south, double west, double north, double east) {

        /** กรอบที่ครอบสองจุด + ขอบเผื่อทุกด้าน (เมตร) — เผื่อเส้นทางที่ต้องอ้อมออกนอกแนวตรง */
        public static Bounds around(GeoPoint a, GeoPoint b, double marginMeters) {
            double dLat = marginMeters / 111_320.0;
            double midLat = Math.toRadians((a.lat() + b.lat()) / 2);
            double dLng = marginMeters / (111_320.0 * Math.max(0.2, Math.cos(midLat)));
            return new Bounds(Math.min(a.lat(), b.lat()) - dLat, Math.min(a.lng(), b.lng()) - dLng,
                    Math.max(a.lat(), b.lat()) + dLat, Math.max(a.lng(), b.lng()) + dLng);
        }
    }

    public RoadGraph fetchRoads(Bounds box) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                .timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("data=" + URLEncoder.encode(query(box), StandardCharsets.UTF_8)))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("Overpass ตอบ " + response.statusCode());
        return parse(response.body());
    }

    /** คำสั่ง Overpass: ถนนที่มอเตอร์ไซค์วิ่งได้ในกรอบ */
    static String query(Bounds box) {
        return String.format(Locale.ROOT,
                "[out:json][timeout:25];way[\"highway\"~\"^(%s)$\"]%s(%.6f,%.6f,%.6f,%.6f);(._;>;);out body;",
                String.join("|", DRIVABLE), MOTORCYCLE_ALLOWED, box.south(), box.west(), box.north(), box.east());
    }

    /** แปลงผล Overpass (node ก่อน แล้ว way) เป็นกราฟ — แยกออกมาให้ test ได้โดยไม่ต้องต่อเน็ต */
    static RoadGraph parse(String json) {
        JsonNode elements = JSON.readTree(json).path("elements");
        RoadGraph graph = new RoadGraph();
        for (JsonNode el : elements)
            if ("node".equals(el.path("type").asString()))
                graph.addNode(el.path("id").asLong(), new GeoPoint(el.path("lat").asDouble(), el.path("lon").asDouble()));

        for (JsonNode el : elements) {
            if (!"way".equals(el.path("type").asString()))
                continue;
            String oneway = el.path("tags").path("oneway").asString(); // ไม่มีแท็ก = วิ่งได้สองทาง
            boolean forward = !"-1".equals(oneway);
            boolean backward = !("yes".equals(oneway) || "true".equals(oneway) || "1".equals(oneway));
            JsonNode nodes = el.path("nodes");
            for (int i = 1; i < nodes.size(); i++)
                graph.addRoad(nodes.get(i - 1).asLong(), nodes.get(i).asLong(), forward, backward);
        }
        return graph;
    }
}
