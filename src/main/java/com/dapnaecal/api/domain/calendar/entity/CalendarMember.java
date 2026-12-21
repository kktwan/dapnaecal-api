package com.dapnaecal.api.domain.calendar.entity;

import com.dapnaecal.api.domain.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Table(name = "calendar_members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CalendarMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_id", nullable = false)
    private Calendar calendar;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 20)
    private String role = "EDITOR";

    @Column(name = "custom_color", length = 20)
    private String customColor;

    @Column(name = "is_visible", nullable = false)
    private boolean visible = true;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private OffsetDateTime joinedAt;

    @Builder
    public CalendarMember(Calendar calendar, User user, String role, String customColor) {
        this.calendar = calendar;
        this.user = user;
        if (role != null) this.role = role;
        this.customColor = customColor;
    }

    public void toggleVisible() {
        this.visible = !this.visible;
    }

    @PrePersist
    void onCreate() {
        this.joinedAt = OffsetDateTime.now();
    }
}
