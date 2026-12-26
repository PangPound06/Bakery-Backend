package com.app.my_project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** คำสั่งและการแปลงผลของ Overpass โดยไม่ต้องต่อเน็ต */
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
    @DisplayName("Overpass: ไม่ขอทางด่วนและถนนที่ห้ามมอเตอร์ไซค์ (ไรเดอร์ใช้มอเตอร์ไซค์)")
    void overpass_query_motorcycleOnly() {
        String query = OverpassClient.query(new OverpassClient.Bounds(13.7, 100.4, 13.8, 100.5));

        assertThat(query)
                .doesNotContain("motorway")
                .contains("[\"motorcycle\"!=\"no\"][\"motorroad\"!=\"yes\"]")
                .contains("(13.700000,100.400000,13.800000,100.500000)");
    }
}
