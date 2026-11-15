-- ════════════════════════════════════════════════════════════════════
-- กติกา: เลข order เปลี่ยนก็ต่อเมื่อการสั่งซื้อสำเร็จแล้วเท่านั้น (BUSINESS_RULES.md ข้อ 1)
--
-- รอบจ่ายเงินที่ไม่สำเร็จถูกลบแถวทิ้ง แต่เลขของมันถูกจองไว้ที่ตารางนี้
-- ให้รอบถัดไปของลูกค้าคนเดิม (ช่องทางเดิม) ได้เลขเดิม — จ่ายสำเร็จแล้วการจองถูกล้าง
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS public.tb_order_code_reservation (
    reservation_key varchar(320) PRIMARY KEY,        -- email + '|' + order_type
    email           varchar(255) NOT NULL,
    order_type      varchar(20)  NOT NULL,           -- online / dine-in
    ord_code        varchar(50)  NOT NULL UNIQUE,
    reserved_at     timestamp    NOT NULL
);

SELECT count(*) AS reserved_codes FROM public.tb_order_code_reservation;
