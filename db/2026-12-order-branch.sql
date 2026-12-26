-- ════════════════════════════════════════════════════════════════════
-- สาขาที่รับผิดชอบคำสั่งซื้อ (BUSINESS_RULES.md ข้อ 15)
--
-- tb_orders.branch_id — กำหนดตอนสั่งซื้อและเก็บถาวร (null = ไม่ระบุสาขา เช่น บิลทานที่ร้าน)
-- ไม่ทำ foreign key โดยตั้งใจ: ลบสาขาแล้วยอดขายเก่าต้องยังแยกตามสาขาเดิมได้
--
-- เติมให้คำสั่งซื้อเดิมเท่าที่มีข้อมูล: สาขาที่มารับ → สาขาที่ไรเดอร์ออกส่ง (เก็บไว้ 7 วันหลังส่งสำเร็จ)
-- ที่เหลือคงเป็น "ไม่ระบุสาขา" เพราะไม่มีหลักฐานว่าสาขาไหนส่ง
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_orders
    ADD COLUMN IF NOT EXISTS branch_id bigint;

CREATE INDEX IF NOT EXISTS idx_orders_branch_id ON public.tb_orders (branch_id);

UPDATE public.tb_orders
SET branch_id = pickup_branch_id
WHERE branch_id IS NULL AND pickup_branch_id IS NOT NULL;

UPDATE public.tb_orders o
SET branch_id = t.origin_branch_id
FROM public.tb_delivery_tracking t
WHERE t.order_id = o.id AND o.branch_id IS NULL AND t.origin_branch_id IS NOT NULL;

SELECT coalesce(b.name, 'ไม่ระบุสาขา') AS branch, count(*) AS orders
FROM public.tb_orders o
LEFT JOIN public.tb_store_branch b ON b.id = o.branch_id
GROUP BY 1
ORDER BY 2 DESC;
