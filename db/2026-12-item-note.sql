-- ════════════════════════════════════════════════════════════════════
-- หมายเหตุต่อสินค้า (ลูกค้าพิมพ์ที่หน้าสินค้า เช่น "ไม่หวาน", "ใส่กล่องของขวัญ")
--
-- ตะกร้า → รายการ order ออนไลน์ / รายการรอบทานในร้าน (และบิลที่คัดลอกจากรอบ)
-- สินค้าเดียวกันแต่หมายเหตุต่างกัน = คนละแถวในตะกร้า
-- ไม่เกี่ยวกับราคา (ราคาคิดที่ server ตามเดิม — BUSINESS_RULES ข้อ 2)
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_cart                ADD COLUMN IF NOT EXISTS note varchar(200);
ALTER TABLE public.tb_order_items         ADD COLUMN IF NOT EXISTS note varchar(200);
ALTER TABLE public.tb_dinein_order_items  ADD COLUMN IF NOT EXISTS note varchar(200);
