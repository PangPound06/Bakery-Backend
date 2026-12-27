-- ════════════════════════════════════════════════════════════════════
-- หมายเลขสมาชิก tb_userregister.member_code เช่น PB-7K3M9QXA (BUSINESS_RULES.md ข้อ 17)
--
-- สุ่ม 8 ตัวจาก 32 ตัวอักษร (ไม่มี I L O U กันอ่านผิด) ≈ 1.1 ล้านล้านแบบ ไม่ได้คำนวณจาก id
-- ฐานข้อมูลออกเลขให้เองทุกครั้งที่เพิ่มแถว (DEFAULT) — สมาชิกเดิมได้เลขตอนรันไฟล์นี้
-- PK ยังเป็น id เดิม ไม่มีตารางไหนต้องแก้ตาม
--
-- รันก่อน deploy backend รอบนี้ (backend ใหม่อ่านคอลัมน์นี้ ถ้ายังไม่มี ลูกค้าจะเข้าสู่ระบบไม่ได้)
-- รันซ้ำได้ เลขเดิมไม่เปลี่ยน
--   Supabase  : Dashboard → SQL Editor → วางทั้งไฟล์ → Run
--   localhost : pgAdmin → db_bakery → Query Tool → วางทั้งไฟล์ → Run
-- ════════════════════════════════════════════════════════════════════

ALTER TABLE public.tb_userregister
    ADD COLUMN IF NOT EXISTS member_code varchar(11) NOT NULL DEFAULT (
        'PB-'
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
        || substr('0123456789ABCDEFGHJKMNPQRSTVWXYZ', 1 + get_byte(uuid_send(gen_random_uuid()), 0) % 32, 1)
    );

CREATE UNIQUE INDEX IF NOT EXISTS ux_userregister_member_code ON public.tb_userregister (member_code);

SELECT count(*) AS members, count(DISTINCT member_code) AS codes, min(member_code) AS example
FROM public.tb_userregister;
