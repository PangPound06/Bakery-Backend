-- ════════════════════════════════════════════════════════════════════
-- ลบคอลัมน์เส้นทาง OpenRouteService ที่ไม่มีโค้ดใช้แล้ว (BUSINESS_RULES.md ข้อเส้นทางจัดส่ง)
--   tb_delivery_tracking.ors_distance_m / ors_duration_s
--
-- รันหลังจาก backend รอบใหม่ขึ้น Live บน Render แล้วเท่านั้น
-- (backend ตัวเก่ายังอ่านสองคอลัมน์นี้ ถ้าลบก่อนหน้าจัดส่งและหน้าติดตามจะใช้ไม่ได้)
-- รันซ้ำได้ · ลบแล้วค่าเดิมในสองคอลัมน์นี้กู้คืนไม่ได้ ข้อมูลอื่นไม่ถูกแตะ
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_delivery_tracking
    DROP COLUMN IF EXISTS ors_distance_m,
    DROP COLUMN IF EXISTS ors_duration_s;
