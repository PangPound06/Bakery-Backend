-- ════════════════════════════════════════════════════════════════════
-- หมายเหตุถึงครัวของแต่ละรอบที่สั่งในร้าน (เช่น "ไม่หวาน แยกจาน")
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_dinein_orders ADD COLUMN IF NOT EXISTS note varchar(200);

SELECT count(*) AS dinein_orders, count(note) AS with_note FROM public.tb_dinein_orders;
