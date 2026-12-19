package com.app.my_project.common;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordHashingTest {

    private final PasswordEncoder encoder = PasswordHashing.encoder();

    @Test
    @DisplayName("รหัสผ่านใหม่เก็บเป็น Argon2id ตามค่าขั้นต่ำของ OWASP (19 MiB, 2 รอบ, ขนาน 1)")
    void encode_usesArgon2idOwaspMinimum() {
        String hash = encoder.encode("pw123");
        assertThat(hash).startsWith("{argon2}$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(hash.length()).isLessThan(255); // คอลัมน์ password เป็น varchar(255)
        assertThat(encoder.matches("pw123", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
    }

    @Test
    @DisplayName("hash bcrypt เดิม (ไม่มีคำนำหน้า) ยังเข้าสู่ระบบได้ และถูกทำเครื่องหมายให้แปลง")
    void legacyBcrypt_stillMatches_andNeedsUpgrade() {
        String legacy = new BCryptPasswordEncoder().encode("pw123");
        assertThat(encoder.matches("pw123", legacy)).isTrue();
        assertThat(encoder.matches("wrong", legacy)).isFalse();
        assertThat(encoder.upgradeEncoding(legacy)).isTrue();
    }

    @Test
    @DisplayName("hash Argon2id ไม่ต้องแปลงซ้ำ")
    void argon2_doesNotNeedUpgrade() {
        assertThat(encoder.upgradeEncoding(encoder.encode("pw123"))).isFalse();
    }

    @Test
    @DisplayName("upgradeIfNeeded: hash เก่า → บันทึก hash Argon2id ที่ใช้รหัสเดิมได้")
    void upgradeIfNeeded_savesNewHash() {
        String legacy = new BCryptPasswordEncoder().encode("pw123");
        AtomicReference<String> saved = new AtomicReference<>();
        boolean upgraded = PasswordHashing.upgradeIfNeeded(encoder, "pw123", legacy, saved::set);
        assertThat(upgraded).isTrue();
        assertThat(saved.get()).startsWith("{argon2}");
        assertThat(encoder.matches("pw123", saved.get())).isTrue();
    }

    @Test
    @DisplayName("upgradeIfNeeded: hash ใหม่อยู่แล้ว / ว่าง → ไม่บันทึก")
    void upgradeIfNeeded_skipsCurrentOrEmpty() {
        AtomicInteger saves = new AtomicInteger();
        assertThat(PasswordHashing.upgradeIfNeeded(encoder, "pw123", encoder.encode("pw123"), h -> saves.incrementAndGet())).isFalse();
        assertThat(PasswordHashing.upgradeIfNeeded(encoder, "pw123", "", h -> saves.incrementAndGet())).isFalse();
        assertThat(PasswordHashing.upgradeIfNeeded(encoder, "pw123", null, h -> saves.incrementAndGet())).isFalse();
        assertThat(saves.get()).isZero();
    }

    @Test
    @DisplayName("upgradeIfNeeded: บันทึกไม่สำเร็จ → ไม่ throw (การเข้าสู่ระบบต้องไม่ล้ม)")
    void upgradeIfNeeded_saveFailure_swallowed() {
        String legacy = new BCryptPasswordEncoder().encode("pw123");
        boolean upgraded = PasswordHashing.upgradeIfNeeded(encoder, "pw123", legacy, h -> {
            throw new IllegalStateException("db down");
        });
        assertThat(upgraded).isFalse();
    }

    @Test
    @DisplayName("คำนวณ hash พร้อมกันได้ไม่เกิน 2 งาน (คุมหน่วยความจำบน Render free plan)")
    void throttle_limitsConcurrency() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        PasswordEncoder slow = new PasswordEncoder() {
            @Override
            public String encode(CharSequence raw) {
                int now = running.incrementAndGet();
                peak.accumulateAndGet(now, Math::max);
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                running.decrementAndGet();
                return "x";
            }

            @Override
            public boolean matches(CharSequence raw, String encoded) {
                return encode(raw).equals(encoded);
            }
        };
        PasswordEncoder throttled = new PasswordHashing.Throttled(slow, PasswordHashing.MAX_CONCURRENT);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 8; i++) {
            pool.submit(() -> {
                start.await();
                return throttled.matches("pw", "x");
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        assertThat(peak.get()).isLessThanOrEqualTo(PasswordHashing.MAX_CONCURRENT);
    }
}
