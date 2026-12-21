package com.dapnaecal.api.domain.integration.entity;

import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Table(name = "google_calendar_tokens")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GoogleCalendarToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "google_email", length = 150)
    private String googleEmail;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "calendar_id")
    private Calendar calendar;

    @Column(name = "access_token", nullable = false, columnDefinition = "TEXT")
    private String accessToken;

    @Column(name = "refresh_token", columnDefinition = "TEXT")
    private String refreshToken;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "last_synced_at")
    private OffsetDateTime lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Builder
    public GoogleCalendarToken(
            User user,
            String googleEmail,
            Calendar calendar,
            String accessToken,
            String refreshToken,
            OffsetDateTime expiresAt
    ) {
        this.user = user;
        this.googleEmail = googleEmail;
        this.calendar = calendar;
        this.accessToken = accessToken;
        this.refreshToken = refreshToken;
        this.expiresAt = expiresAt;
    }

    public void updateTokens(String googleEmail, Calendar calendar, String accessToken, String refreshToken, OffsetDateTime expiresAt) {
        if (googleEmail != null) this.googleEmail = googleEmail;
        if (calendar != null) this.calendar = calendar;
        this.accessToken = accessToken;
        if (refreshToken != null && !refreshToken.isBlank()) {
            this.refreshToken = refreshToken;
        }
        this.expiresAt = expiresAt;
    }

    public void markSynced(OffsetDateTime when) {
        this.lastSyncedAt = when;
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
