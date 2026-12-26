package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * พิกัด → ที่อยู่ภาษาไทย จาก Nominatim ของ OpenStreetMap (ฟรี ไม่ต้องมี key)
 *
 * เงื่อนไขการใช้งาน https://operations.osmfoundation.org/policies/nominatim/ ที่คลาสนี้ดูแลให้:
 * - ไม่เกิน 1 ครั้งต่อวินาทีรวมลูกค้าทุกคน (คิวยาวเกิน MAX_WAIT = ไม่ถาม ให้ลูกค้าพิมพ์เอง)
 * - ระบุตัวตนใน User-Agent และจำผลไว้ ไม่ถามพิกัดเดิมซ้ำ
 * - ปิดหรือเปลี่ยนผู้ให้บริการได้โดยไม่ต้องแก้โค้ด (GEOCODE_URL ใน Render · เว้นว่าง = ปิด)
 * ส่งไปแค่พิกัดที่ปัดแล้ว (~11 เมตร) ไม่มีชื่อ เบอร์ หรืออีเมลลูกค้า
 */
@Component
public class ReverseGeocoder {

    private static final Logger log = LoggerFactory.getLogger(ReverseGeocoder.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String USER_AGENT = "PoundBakery-checkout/1.0 (+https://poundbakeryshop.com)";
    private static final long INTERVAL_MS = 1_100;
    private static final long MAX_WAIT_MS = 3_000;
    private static final int CACHE_SIZE = 500;

    private final String endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private long nextSlot;

    private final Map<String, String> cache = Collections.synchronizedMap(new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > CACHE_SIZE;
        }
    });

    public ReverseGeocoder(@Value("${geocode.url:}") String endpoint) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
    }

    /** empty = หาไม่ได้ (ปิดอยู่ / คิวยาว / บริการล่ม / ไม่มีข้อมูลตรงนั้น) — ลูกค้าพิมพ์เองได้เสมอ */
    public Optional<String> addressAt(GeoPoint point) {
        if (endpoint.isEmpty())
            return Optional.empty();
        String query = String.format(Locale.ROOT, "lat=%.4f&lon=%.4f", point.lat(), point.lng());
        String known = cache.get(query);
        if (known != null)
            return Optional.of(known);
        try {
            if (!waitForTurn())
                return Optional.empty();
            Optional<String> address = parse(fetch(query));
            address.ifPresent(a -> cache.put(query, a));
            return address;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("แปลงพิกัดเป็นที่อยู่ไม่สำเร็จ: {}", e.toString());
            return Optional.empty();
        }
    }

    private String fetch(String query) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create(endpoint + "?format=jsonv2&zoom=18&addressdetails=1&accept-language=th&" + query))
                .timeout(Duration.ofSeconds(6))
                .header("User-Agent", USER_AGENT)
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("Nominatim ตอบ " + response.statusCode());
        return response.body();
    }

    /** จองคิวแล้วรอ — false = คิวยาวเกินกว่าที่ลูกค้าจะรอ */
    private boolean waitForTurn() throws InterruptedException {
        long wait;
        synchronized (this) {
            long now = System.currentTimeMillis();
            wait = Math.max(0, nextSlot - now);
            if (wait > MAX_WAIT_MS)
                return false;
            nextSlot = now + wait + INTERVAL_MS;
        }
        Thread.sleep(wait);
        return true;
    }

    /** "ถนนฉลองกรุง แขวงลำปลาทิว เขตลาดกระบัง กรุงเทพมหานคร 10520" */
    static Optional<String> parse(String json) {
        JsonNode root = JSON.readTree(json);
        JsonNode address = root.path("address");
        String display = root.path("display_name").asString("");
        if (display.isBlank() || !"th".equals(address.path("country_code").asString("")))
            return Optional.empty();

        List<String> parts = new ArrayList<>(List.of(display.split(",\\s*")));
        parts.remove(address.path("country").asString(""));
        // ชื่อร้าน/สถานที่ที่ใกล้หมุดอาจไม่ใช่ที่ที่ลูกค้าอยู่ — ตัดออก เก็บเฉพาะถนนและเขตการปกครอง
        String place = root.path("name").asString("");
        if (!place.isBlank() && !place.equals(address.path("road").asString("")))
            parts.remove(place);
        return parts.isEmpty() ? Optional.empty() : Optional.of(String.join(" ", parts));
    }
}
