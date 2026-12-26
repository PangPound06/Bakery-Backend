-- ════════════════════════════════════════════════════════════════════
-- สต็อก โต๊ะ และการจองแยกตามสาขา (BUSINESS_RULES.md ข้อ 15–16)
--
-- 1) tb_branch_stock — จำนวนของแต่ละสินค้าในแต่ละสาขา (ไม่มีแถว = 0)
--    tb_products."stockQuantity" ยังอยู่: 9999 = สินค้าทำสด (ไม่นับสต็อก ทุกสาขาขายได้) · นอกนั้น = ยอดรวมทุกสาขา
--    สต็อกที่มีอยู่ตอนนี้ยกให้ "สาขาแรก" ทั้งหมด (สาขาที่เปิดอยู่ ลำดับบนสุดในหน้า Manage Branches)
-- 2) tb_dinein_orders.branch_id / tb_reservations.branch_id — โต๊ะ 5 ของแต่ละสาขาเป็นคนละโต๊ะ
--    รอบอาหารที่ยังไม่จ่ายและการจองเดิมเป็นของสาขาแรก
--
-- ต้องมีสาขาในหน้า Manage Branches อย่างน้อย 1 สาขาก่อนรัน
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้ (สินค้าที่แบ่งไปหลายสาขาแล้วไม่ถูกแตะ)
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS public.tb_branch_stock (
    product_id bigint  NOT NULL, -- tb_products.id (ลบสินค้าแล้ว ProductService.delete ลบแถวนี้ตาม)
    branch_id  bigint  NOT NULL REFERENCES public.tb_store_branch(id) ON DELETE CASCADE,
    quantity   integer NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    PRIMARY KEY (product_id, branch_id)
);

CREATE INDEX IF NOT EXISTS ix_branch_stock_branch ON public.tb_branch_stock (branch_id);

-- สินค้าที่ยังไม่เคยแบ่งสาขา → ยกให้สาขาแรก
INSERT INTO public.tb_branch_stock (product_id, branch_id, quantity)
SELECT p.id, b.id, greatest(coalesce(p."stockQuantity", 0), 0)
FROM public.tb_products p
CROSS JOIN (SELECT id FROM public.tb_store_branch ORDER BY active DESC, sort_order, id LIMIT 1) b
WHERE coalesce(p."stockQuantity", 0) <> 9999
  AND NOT EXISTS (SELECT 1 FROM public.tb_branch_stock s WHERE s.product_id = p.id);

-- ขายไปแล้วระหว่างรอ deploy (backend เก่าตัดแค่ยอดรวม) → รันซ้ำแล้วสาขาเดียวที่มีจะตรงกับยอดรวมอีกครั้ง
UPDATE public.tb_branch_stock s
SET quantity = greatest(coalesce(p."stockQuantity", 0), 0)
FROM public.tb_products p
WHERE p.id = s.product_id
  AND coalesce(p."stockQuantity", 0) <> 9999
  AND (SELECT count(*) FROM public.tb_branch_stock x WHERE x.product_id = s.product_id) = 1;

ALTER TABLE public.tb_dinein_orders ADD COLUMN IF NOT EXISTS branch_id bigint;
ALTER TABLE public.tb_reservations  ADD COLUMN IF NOT EXISTS branch_id bigint;

CREATE INDEX IF NOT EXISTS idx_dinein_branch ON public.tb_dinein_orders (branch_id);
CREATE INDEX IF NOT EXISTS idx_reservations_branch_table_date
    ON public.tb_reservations (branch_id, table_no, reservation_date);

UPDATE public.tb_dinein_orders
SET branch_id = (SELECT id FROM public.tb_store_branch ORDER BY active DESC, sort_order, id LIMIT 1)
WHERE branch_id IS NULL;

UPDATE public.tb_reservations
SET branch_id = (SELECT id FROM public.tb_store_branch ORDER BY active DESC, sort_order, id LIMIT 1)
WHERE branch_id IS NULL;

SELECT b.name AS branch, count(s.product_id) AS products, coalesce(sum(s.quantity), 0) AS pieces
FROM public.tb_store_branch b
LEFT JOIN public.tb_branch_stock s ON s.branch_id = b.id
GROUP BY b.id, b.name, b.sort_order
ORDER BY b.sort_order, b.id;
