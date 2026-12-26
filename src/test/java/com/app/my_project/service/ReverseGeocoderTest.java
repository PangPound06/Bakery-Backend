package com.app.my_project.service;

import com.app.my_project.common.GeoPoint;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** พิกัด → ที่อยู่ภาษาไทย (ไม่ต่อเน็ตจริง) */
class ReverseGeocoderTest {

    private static final String KMITL = """
            {"name":"","display_name":"ถนนฉลองกรุง, แขวงลำปลาทิว, เขตลาดกระบัง, กรุงเทพมหานคร, 10520, ประเทศไทย",
             "address":{"road":"ถนนฉลองกรุง","country":"ประเทศไทย","country_code":"th"}}""";

    @Test
    @DisplayName("ได้ที่อยู่ไทยไม่มีชื่อประเทศ และตัดชื่อร้านที่บังเอิญอยู่ใกล้หมุด")
    void parse_thaiAddress() {
        assertThat(ReverseGeocoder.parse(KMITL)).contains("ถนนฉลองกรุง แขวงลำปลาทิว เขตลาดกระบัง กรุงเทพมหานคร 10520");
        assertThat(ReverseGeocoder.parse("""
                {"name":"ร้านกาแฟ","display_name":"ร้านกาแฟ, 12, ถนนพหลโยธิน, เขตจตุจักร, ประเทศไทย",
                 "address":{"road":"ถนนพหลโยธิน","country":"ประเทศไทย","country_code":"th"}}"""))
                .contains("12 ถนนพหลโยธิน เขตจตุจักร");
        assertThat(ReverseGeocoder.parse("""
                {"name":"ถนนสุขุมวิท","display_name":"ถนนสุขุมวิท, เขตวัฒนา, ประเทศไทย",
                 "address":{"road":"ถนนสุขุมวิท","country":"ประเทศไทย","country_code":"th"}}"""))
                .contains("ถนนสุขุมวิท เขตวัฒนา");
    }

    @Test
    @DisplayName("ไม่มีข้อมูล หรืออยู่นอกประเทศไทย → หาไม่ได้")
    void parse_nothing() {
        assertThat(ReverseGeocoder.parse("{\"error\":\"Unable to geocode\"}")).isEmpty();
        assertThat(ReverseGeocoder.parse("""
                {"display_name":"Vientiane, Laos","address":{"country":"Laos","country_code":"la"}}""")).isEmpty();
    }

    @Test
    @DisplayName("ระบุตัวตน · จุดเดิมไม่ถามซ้ำ · บริการล่มไม่ throw · ไม่ตั้ง URL = ปิด")
    void politeAndSafe() throws Exception {
        List<String> agents = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/reverse", x -> {
            agents.add(x.getRequestHeaders().getFirst("User-Agent"));
            boolean broken = x.getRequestURI().getQuery().contains("lat=15");
            byte[] body = KMITL.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(broken ? 500 : 200, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
        try {
            ReverseGeocoder geocoder = new ReverseGeocoder("http://127.0.0.1:" + server.getAddress().getPort() + "/reverse");
            assertThat(geocoder.addressAt(new GeoPoint(13.7299, 100.7782))).isPresent();
            assertThat(geocoder.addressAt(new GeoPoint(13.72991, 100.77821))).isPresent();
            assertThat(agents).hasSize(1).allMatch(a -> a.startsWith("PoundBakery"));

            assertThat(geocoder.addressAt(new GeoPoint(15, 100))).isEmpty();
            assertThat(agents).hasSize(2);
        } finally {
            server.stop(0);
        }
        assertThat(new ReverseGeocoder("").addressAt(new GeoPoint(13.7, 100.5))).isEmpty();
    }
}
