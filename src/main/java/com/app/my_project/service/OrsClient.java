package com.app.my_project.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import com.app.my_project.common.GeoPoint;

/**
 * เส้นทางจาก OpenRouteService (ฟรี 2,000 ครั้ง/วัน ต้องมี API key จาก account.heigit.org) — ใช้เทียบกับ A* และเป็นทางสำรอง
 *
 * ใช้ host ใหม่ api.heigit.org (api.openrouteservice.org ถูกปิดตั้งแต่ พ.ย. 2026 ตอบ 410)
 * ส่ง key ใน header Authorization และพิกัดเป็น JSON [lng, lat]
 *
 * ไม่ได้ตั้ง ORS_API_KEY = ปิดใช้งานเงียบ ๆ ระบบยังทำงานด้วย A* อย่างเดียว
 */
@Component
public class OrsClient {

    private static final String ENDPOINT = "https://api.heigit.org/openrouteservice/v2/directions/driving-car/geojson";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record OrsRoute(List<GeoPoint> path, double meters, double seconds) {}

    private final String apiKey;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public OrsClient(@Value("${ors.api-key:}") String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public boolean isEnabled() {
        return !apiKey.isEmpty();
    }

    public Optional<OrsRoute> route(GeoPoint from, GeoPoint to) throws IOException, InterruptedException {
        if (!isEnabled())
            return Optional.empty();
        String body = String.format(Locale.ROOT, "{\"coordinates\":[[%.6f,%.6f],[%.6f,%.6f]]}",
                from.lng(), from.lat(), to.lng(), to.lat());
        HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", apiKey)
                .header("Content-Type", "application/json")
                .header("User-Agent", OverpassClient.USER_AGENT)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("OpenRouteService ตอบ " + response.statusCode());
        return parse(response.body());
    }

    /** GeoJSON → เส้นทาง (พิกัดใน GeoJSON เป็น [lng, lat]) */
    static Optional<OrsRoute> parse(String json) {
        JsonNode feature = JSON.readTree(json).path("features").path(0);
        if (feature.isMissingNode())
            return Optional.empty();
        JsonNode summary = feature.path("properties").path("summary");
        List<GeoPoint> path = new ArrayList<>();
        for (JsonNode c : feature.path("geometry").path("coordinates"))
            path.add(new GeoPoint(c.path(1).asDouble(), c.path(0).asDouble()));
        return Optional.of(new OrsRoute(path, summary.path("distance").asDouble(), summary.path("duration").asDouble()));
    }
}
