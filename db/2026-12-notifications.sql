-- ════════════════════════════════════════════════════════════════════
-- ระบบแจ้งเตือนลูกค้า: แจ้งว่ากระบวนการถึงขั้นตอนไหนแล้ว
-- (คำสั่งซื้อออนไลน์ · คำขอยกเลิก/คืนเงิน · จองโต๊ะ · รอบอาหารทานที่ร้าน)
--
-- แถวถูกสร้างอัตโนมัติเมื่อสถานะในตารางต้นทางเปลี่ยน (ดู notification/StatusChangeListener)
-- เก็บแค่ "ชนิด + ขั้นตอน" ข้อความไทย/อังกฤษสร้างที่หน้าเว็บ
--
-- รันก่อน deploy backend รอบนี้ / รันซ้ำได้
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

CREATE TABLE IF NOT EXISTS public.tb_notification (
    id          bigserial    PRIMARY KEY,
    email       varchar(255) NOT NULL,           -- เจ้าของ (ตัวพิมพ์เล็กเสมอ)
    kind        varchar(30)  NOT NULL,           -- order / cancel_request / reservation / dine_in_round
    stage       varchar(30)  NOT NULL,           -- ขั้นตอนที่ถึง เช่น paid, shipping, confirmed
    ref_id      bigint,                          -- id ของแถวต้นทาง
    ref_code    varchar(50),                     -- เลข order / เลขจอง ที่แสดงให้ลูกค้าเห็น
    detail      varchar(50),                     -- ข้อมูลประกอบ: pickup/delivery หรือเลขโต๊ะ
    read_at     timestamp,                       -- null = ยังไม่อ่าน
    created_at  timestamp    NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notification_email_created
    ON public.tb_notification (email, created_at DESC);

SELECT count(*) AS notifications FROM public.tb_notification;
