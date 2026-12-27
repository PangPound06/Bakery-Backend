package com.app.my_project.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "tb_userregister", indexes = {
        @Index(name = "idx_users_google_id", columnList = "google_id")
})
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** หมายเลขสมาชิก PB-XXXXXXXX — ฐานข้อมูลสุ่มให้ตอนเพิ่มแถว (db/2026-12-member-code.sql) แก้จากโค้ดไม่ได้ */
    @Column(name = "member_code", length = 11, unique = true, insertable = false, updatable = false)
    private String memberCode;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = true) // nullable สำหรับ Google Login (ไม่มี password)
    private String password;

    private String fullname;

    @Column(name = "google_id", unique = true)
    private String googleId;

    @Column(name = "profile_image")
    private String profileImage;

    @Column(name = "auth_provider")
    private String authProvider; // "local" หรือ "google"

    // ===== Getters and Setters =====
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getMemberCode() {
        return memberCode;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getFullname() {
        return fullname;
    }

    public void setFullname(String fullname) {
        this.fullname = fullname;
    }

    public String getGoogleId() {
        return googleId;
    }

    public void setGoogleId(String googleId) {
        this.googleId = googleId;
    }

    public String getProfileImage() {
        return profileImage;
    }

    public void setProfileImage(String profileImage) {
        this.profileImage = profileImage;
    }

    public String getAuthProvider() {
        return authProvider;
    }

    public void setAuthProvider(String authProvider) {
        this.authProvider = authProvider;
    }
}