-- ════════════════════════════════════════════════════════════════════
-- พนักงาน: สาขาที่ประจำ + Owner มีได้คนเดียว (BUSINESS_RULES.md ข้อ 13)
--
-- 1) tb_admin.branch_id — สาขาที่พนักงานประจำ (null = ยังไม่ระบุสาขา) ลบสาขาแล้วพนักงานกลับเป็น "ไม่ระบุ"
-- 2) unique index กันมี Owner มากกว่า 1 คนในระดับฐานข้อมูล (ถ้ามี Owner ซ้ำอยู่แล้ว คำสั่งนี้จะ error — แก้ข้อมูลก่อน)
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_admin
    ADD COLUMN IF NOT EXISTS branch_id bigint REFERENCES public.tb_store_branch(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS ix_admin_branch ON public.tb_admin (branch_id);

CREATE UNIQUE INDEX IF NOT EXISTS ux_admin_single_owner
    ON public.tb_admin ((lower(role)))
    WHERE lower(role) = 'owner';

SELECT lower(coalesce(role, 'admin')) AS role, count(*) AS staff
FROM public.tb_admin
GROUP BY 1
ORDER BY 1;
