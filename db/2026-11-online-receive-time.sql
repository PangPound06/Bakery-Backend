-- ════════════════════════════════════════════════════════════════════
-- สั่งออนไลน์: เลือกจัดส่ง / มารับที่ร้าน + เวลารับสินค้า + สาขาที่มารับ
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

-- delivery / pickup (null = order เก่า ถือเป็นจัดส่ง)
ALTER TABLE public.tb_orders ADD COLUMN IF NOT EXISTS fulfillment varchar(20);
-- เวลาที่ลูกค้าเลือกรับ/ให้ส่ง (null = เร็วที่สุด)
ALTER TABLE public.tb_orders ADD COLUMN IF NOT EXISTS receive_at timestamp;
-- สาขาที่มารับ (เฉพาะ pickup) — ชื่อสาขาคัดลอกไว้ใน receiver_address ด้วย
ALTER TABLE public.tb_orders ADD COLUMN IF NOT EXISTS pickup_branch_id bigint;

SELECT count(*) AS orders, count(fulfillment) AS with_fulfillment FROM public.tb_orders;
