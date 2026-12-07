-- ════════════════════════════════════════════════════════════════════
-- ระบบติดตามการจัดส่ง (BUSINESS_RULES.md ข้อ 11)
--
-- 1) พิกัดปลายทางที่ลูกค้าปักหมุดตอนสั่งซื้อแบบจัดส่ง (order เก่า = null)
-- 2) ข้อมูลการจัดส่งหนึ่งแถวต่อ order: เส้นทางที่วางแผน (A* / ORS) + ตำแหน่งไรเดอร์ล่าสุด
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_orders ADD COLUMN IF NOT EXISTS delivery_lat double precision;
ALTER TABLE public.tb_orders ADD COLUMN IF NOT EXISTS delivery_lng double precision;

CREATE TABLE IF NOT EXISTS public.tb_delivery_tracking (
    order_id          bigint           PRIMARY KEY,   -- tb_orders.id
    origin_branch_id  bigint,                         -- สาขาที่ออกส่ง (ใกล้ลูกค้าที่สุด)
    origin_lat        double precision NOT NULL,
    origin_lng        double precision NOT NULL,
    route_json        text,                           -- [[lat,lng], ...] เส้นทางที่ใช้แสดง
    route_source      varchar(20),                    -- astar / ors / straight
    route_distance_m  double precision,
    astar_distance_m  double precision,               -- ผล A* ของเรา (เก็บไว้เทียบ)
    astar_nodes       integer,                        -- จำนวน node ที่ A* เปิดดู
    ors_distance_m    double precision,               -- ผล OpenRouteService (ถ้ามี API key)
    ors_duration_s    double precision,
    rider_lat         double precision,
    rider_lng         double precision,
    rider_updated_at  timestamp,
    started_at        timestamp        NOT NULL,
    completed_at      timestamp
);

SELECT count(*) AS delivery_tracking FROM public.tb_delivery_tracking;
