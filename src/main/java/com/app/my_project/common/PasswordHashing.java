package com.app.my_project.common;

import java.util.Map;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * การเก็บรหัสผ่าน — Argon2id (OWASP อันดับ 1) และยังอ่าน hash bcrypt เดิมได้
 *
 * - hash ใหม่ขึ้นต้น "{argon2}" · hash เก่าที่ไม่มีคำนำหน้า = bcrypt (ระบบเดิม) ยังเข้าสู่ระบบได้
 * - เข้าสู่ระบบสำเร็จด้วย hash แบบเก่า → แปลงเป็น Argon2id ({@link #upgradeIfNeeded})
 * - ห้ามถอด bcrypt ออก และห้าม rollback backend ไปเวอร์ชันก่อนใช้ Argon2id — บัญชีที่แปลงแล้วจะเข้าไม่ได้
 *   (BUSINESS_RULES ข้อ 14)
 */
public final class PasswordHashing {

    private static final Logger log = LoggerFactory.getLogger(PasswordHashing.class);

    /** ค่าขั้นต่ำของ OWASP: หน่วยความจำ 19 MiB, ทำซ้ำ 2 รอบ, ขนาน 1 — Render free plan (0.1 CPU / 512 MB) รับไหว */
    public static final int MEMORY_KIB = 19 * 1024;
    public static final int ITERATIONS = 2;
    public static final int PARALLELISM = 1;
    public static final int SALT_BYTES = 16;
    public static final int HASH_BYTES = 32;

    /** คำนวณ hash พร้อมกันได้ไม่เกินเท่านี้ — หน่วยความจำเพิ่มสูงสุด ≈ 2 × 19 MiB ไม่ว่าคนเข้าพร้อมกันกี่คน */
    public static final int MAX_CONCURRENT = 2;

    /** ใช้เวลานานกว่านี้ (ms) ให้ log เตือน — server ช้า/โดนยิงรัว */
    static final long SLOW_MS = 1500;

    private PasswordHashing() {
    }

    /** encoder ที่ทั้งระบบใช้ (bean ใน SecurityConfig) */
    public static PasswordEncoder encoder() {
        Argon2PasswordEncoder argon2 = new Argon2PasswordEncoder(SALT_BYTES, HASH_BYTES, PARALLELISM, MEMORY_KIB, ITERATIONS);
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
        DelegatingPasswordEncoder delegating = new DelegatingPasswordEncoder("argon2",
                Map.of("argon2", argon2, "bcrypt", bcrypt));
        // hash เดิมในฐานข้อมูลเป็น bcrypt ล้วน ไม่มี "{bcrypt}" นำหน้า
        delegating.setDefaultPasswordEncoderForMatches(bcrypt);
        return new Throttled(delegating, MAX_CONCURRENT);
    }

    /**
     * เข้าสู่ระบบสำเร็จแล้ว — ถ้า hash ยังเป็นแบบเก่า ให้ hash ใหม่ด้วย Argon2id แล้วบันทึกผ่าน save
     *
     * ไม่ throw: แปลงไม่สำเร็จก็แค่ใช้ hash เดิมต่อ ไม่ควรทำให้การเข้าสู่ระบบล้ม
     *
     * @return true ถ้าแปลงและบันทึกแล้ว
     */
    public static boolean upgradeIfNeeded(PasswordEncoder encoder, String rawPassword, String storedHash,
            java.util.function.Consumer<String> save) {
        try {
            if (storedHash == null || storedHash.isEmpty() || !encoder.upgradeEncoding(storedHash))
                return false;
            save.accept(encoder.encode(rawPassword));
            return true;
        } catch (RuntimeException e) {
            log.warn("แปลง hash รหัสผ่านเป็น Argon2id ไม่สำเร็จ — ใช้ hash เดิมต่อ", e);
            return false;
        }
    }

    /** จำกัดจำนวนการคำนวณ hash พร้อมกัน + log เวลาที่ใช้ */
    static final class Throttled implements PasswordEncoder {
        private final PasswordEncoder delegate;
        private final Semaphore permits;

        Throttled(PasswordEncoder delegate, int maxConcurrent) {
            this.delegate = delegate;
            this.permits = new Semaphore(maxConcurrent, true);
        }

        @Override
        public String encode(CharSequence rawPassword) {
            return timed("encode", () -> delegate.encode(rawPassword));
        }

        @Override
        public boolean matches(CharSequence rawPassword, String encodedPassword) {
            return timed("matches", () -> delegate.matches(rawPassword, encodedPassword));
        }

        @Override
        public boolean upgradeEncoding(String encodedPassword) {
            return delegate.upgradeEncoding(encodedPassword); // อ่านคำนำหน้าเฉยๆ ไม่ต้องคำนวณ
        }

        private <T> T timed(String op, java.util.function.Supplier<T> work) {
            long start = System.nanoTime();
            permits.acquireUninterruptibly();
            try {
                return work.get();
            } finally {
                permits.release();
                long ms = (System.nanoTime() - start) / 1_000_000;
                if (ms >= SLOW_MS)
                    log.warn("password {} ใช้เวลา {} ms (รวมเวลารอคิว)", op, ms);
                else
                    log.info("password {} ใช้เวลา {} ms", op, ms);
            }
        }
    }
}
