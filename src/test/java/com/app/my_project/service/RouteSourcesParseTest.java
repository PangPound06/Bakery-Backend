package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.app.my_project.common.GeoPoint;

import static org.assertj.core.api.Assertions.assertThat;

/** แปลงผลจาก Overpass / OpenRouteService โดยไม่ต้องต่อเน็ต */
class RouteSourcesParseTest {

    @Test
    @DisplayName("Overpass: ถนนสองทางได้ edge สองทิศ · oneway=yes ได้ทิศเดียว")
    void overpass_parse() {
        String json = """
                {"elements":[
                  {"type":"node","id":1,"lat":13.750,"lon":100.500},
                  {"type":"node","id":2,"lat":13.751,"lon":100.500},
                  {"type":"node","id":3,"lat":13.752,"lon":100.500},
                  {"type":"way","id":10,"nodes":[1,2],"tags":{"highway":"residential"}},
                  {"type":"way","id":11,"nodes":[2,3],"tags":{"highway":"primary","oneway":"yes"}}
                ]}""";

        RoadGraph g = OverpassClient.parse(json);

        assertThat(g.size()).isEqualTo(3);
        assertThat(g.edgesFrom(0)).hasSize(1);          // 1→2
        assertThat(g.edgesFrom(1)).hasSize(2);          // 2→1, 2→3
        assertThat(g.edgesFrom(2)).isEmpty();           // 3→2 ไม่ได้ (ทางเดียว)
    }

    @Test
    @DisplayName("ORS: พิกัด GeoJSON [lng,lat] กลับเป็น lat,lng + ระยะ/เวลา")
    void ors_parse() {
        String json = """
                {"features":[{"properties":{"summary":{"distance":1234.5,"duration":300}},
                  "geometry":{"coordinates":[[100.50,13.75],[100.51,13.76]]}}]}""";

        OrsClient.OrsRoute r = OrsClient.parse(json).orElseThrow();

        assertThat(r.path()).containsExactly(new GeoPoint(13.75, 100.50), new GeoPoint(13.76, 100.51));
        assertThat(r.meters()).isEqualTo(1234.5);
        assertThat(r.seconds()).isEqualTo(300);
    }
}
