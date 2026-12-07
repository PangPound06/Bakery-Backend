-- ════════════════════════════════════════════════════════════════════
-- ระบบจัดซื้อจาก Supplier (BUSINESS_RULES.md ข้อ 12)
--
-- 1) รายการวัตถุดิบ/ของที่ร้านซื้อ (tb_supply_items) — ชื่อเดียวกันรวมยอดได้ ไม่พิมพ์เองทุกครั้ง
-- 2) PO หนึ่งใบมีได้หลายรายการ (tb_purchase_order_items)
-- 3) วันที่รับของ · วันครบกำหนดชำระ (วันที่รับ + เงื่อนไข Net ของ Supplier) · วันที่จ่าย
-- 4) ย้าย PO เดิม (1 ใบ = 1 รายการ) มาเป็นบรรทัดแรกของใบนั้น — ข้อมูลเดิมไม่หาย
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS public.tb_supply_items (
    id          bigserial    PRIMARY KEY,
    name        varchar(120) NOT NULL,
    unit        varchar(20)  NOT NULL,                      -- กก. / ลิตร / ถุง ...
    category    varchar(30)  NOT NULL DEFAULT 'วัตถุดิบ',   -- วัตถุดิบ / บรรจุภัณฑ์ / อุปกรณ์
    active      boolean      NOT NULL DEFAULT true,         -- ปิดใช้ = เลือกใน PO ใหม่ไม่ได้ (ประวัติเดิมยังอยู่)
    created_at  timestamp    NOT NULL DEFAULT now()
);
-- ชื่อ + หน่วยเดียวกันมีได้แถวเดียว ("แป้งสาลี กก." กับ "แป้งสาลี ถุง" เป็นคนละรายการ)
CREATE UNIQUE INDEX IF NOT EXISTS ux_supply_items_name_unit ON public.tb_supply_items (lower(name), unit);

CREATE TABLE IF NOT EXISTS public.tb_purchase_order_items (
    id              bigserial        PRIMARY KEY,
    po_id           bigint           NOT NULL REFERENCES public.tb_purchase_orders(id) ON DELETE CASCADE,
    supply_item_id  bigint           NOT NULL REFERENCES public.tb_supply_items(id),
    item_name       varchar(120)     NOT NULL,   -- ชื่อ/หน่วย ณ วันที่สั่ง (แก้ชื่อรายการทีหลัง PO เก่าไม่เปลี่ยน)
    unit            varchar(20)      NOT NULL,
    qty             double precision NOT NULL,
    unit_price      double precision NOT NULL,
    line_total      double precision NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_po_items_po ON public.tb_purchase_order_items (po_id);
CREATE INDEX IF NOT EXISTS ix_po_items_supply_item ON public.tb_purchase_order_items (supply_item_id);

ALTER TABLE public.tb_purchase_orders ADD COLUMN IF NOT EXISTS received_at timestamp;
ALTER TABLE public.tb_purchase_orders ADD COLUMN IF NOT EXISTS due_date    date;
ALTER TABLE public.tb_purchase_orders ADD COLUMN IF NOT EXISTS paid_at     timestamp;

-- ── ย้ายข้อมูล PO เดิม ──────────────────────────────────────────────
-- รายการจากชื่อที่เคยพิมพ์ (ชื่อ+หน่วยซ้ำกันรวมเป็นรายการเดียว)
INSERT INTO public.tb_supply_items (name, unit, category)
SELECT DISTINCT ON (lower(trim(po.item_name)), coalesce(nullif(trim(po.item_unit), ''), 'ชิ้น'))
       trim(po.item_name),
       coalesce(nullif(trim(po.item_unit), ''), 'ชิ้น'),
       coalesce(s.category, 'วัตถุดิบ')
FROM public.tb_purchase_orders po
LEFT JOIN public.tb_suppliers s ON s.id = po.supplier_id
WHERE nullif(trim(po.item_name), '') IS NOT NULL
ORDER BY lower(trim(po.item_name)), coalesce(nullif(trim(po.item_unit), ''), 'ชิ้น'), po.id
ON CONFLICT DO NOTHING;

-- PO เดิมแต่ละใบ → บรรทัดแรก (ข้ามใบที่ย้ายแล้ว)
INSERT INTO public.tb_purchase_order_items (po_id, supply_item_id, item_name, unit, qty, unit_price, line_total)
SELECT po.id, si.id, si.name, si.unit,
       coalesce(po.item_qty, 1),
       coalesce(po.item_price, 0),
       coalesce(po.total, coalesce(po.item_qty, 1) * coalesce(po.item_price, 0))
FROM public.tb_purchase_orders po
JOIN public.tb_supply_items si
  ON lower(si.name) = lower(trim(po.item_name))
 AND si.unit = coalesce(nullif(trim(po.item_unit), ''), 'ชิ้น')
WHERE NOT EXISTS (SELECT 1 FROM public.tb_purchase_order_items li WHERE li.po_id = po.id);

-- PO ที่ได้รับของแล้วแต่ไม่มีวันที่รับ (ข้อมูลเก่า) → ใช้วันที่สร้าง PO แทน แล้วคิดวันครบกำหนดจากเงื่อนไข Net
UPDATE public.tb_purchase_orders SET received_at = created_at
WHERE po_status = 'delivered' AND received_at IS NULL;

UPDATE public.tb_purchase_orders po
SET due_date = po.received_at::date + coalesce(substring(s.payment_terms FROM '[0-9]+')::int, 0)
FROM public.tb_suppliers s
WHERE s.id = po.supplier_id AND po.received_at IS NOT NULL AND po.due_date IS NULL;

-- คอลัมน์ item_name / item_qty / item_unit / item_price ใน tb_purchase_orders เลิกใช้แล้ว (เก็บไว้ก่อน
-- ให้ backend เวอร์ชันเก่ายังทำงานได้ระหว่าง deploy) — ลบได้ในรอบถัดไป

SELECT (SELECT count(*) FROM public.tb_supply_items)         AS supply_items,
       (SELECT count(*) FROM public.tb_purchase_order_items) AS po_lines,
       (SELECT count(*) FROM public.tb_purchase_orders)      AS purchase_orders;
