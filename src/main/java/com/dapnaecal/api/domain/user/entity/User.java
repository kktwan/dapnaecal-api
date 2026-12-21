package com.dapnaecal.api.domain.user.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false, length = 50)
    private String timezone = "Asia/Seoul";

    @Column(nullable = false, length = 20)
    private String role = "USER";

    @Column(nullable = false, length = 20)
    private String provider = "LOCAL";

    @Column(name = "provider_id", length = 120)
    private String providerId;

    @Column(name = "avatar_url", length = 500)
    private String avatarUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Builder
    public User(String email, String passwordHash, String name, String timezone, String provider, String providerId, String avatarUrl) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.name = name;
        if (timezone != null) this.timezone = timezone;
        if (provider != null) this.provider = provider;
        this.providerId = providerId;
        this.avatarUrl = avatarUrl;
    }

    public void updateProfile(String name, String avatarUrl) {
        if (name != null && !name.isBlank()) this.name = name;
        if (avatarUrl != null && !avatarUrl.isBlank()) this.avatarUrl = avatarUrl;
    }

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
    }
}
