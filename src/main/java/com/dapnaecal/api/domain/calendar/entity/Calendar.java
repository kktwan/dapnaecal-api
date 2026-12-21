package com.dapnaecal.api.domain.calendar.entity;

import com.dapnaecal.api.domain.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Table(name = "calendars")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Calendar {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(length = 255)
    private String description;

    @Column(nullable = false, length = 20)
    private String color = "#3182F6";

    @Column(nullable = false, length = 20)
    private String type = "PERSONAL";

    @Column(name = "is_default", nullable = false)
    private boolean defaultCalendar = false;

    @Column(name = "invite_code", unique = true, length = 40)
    private String inviteCode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Builder
    public Calendar(User owner, String name, String description, String color, String type, boolean defaultCalendar, String inviteCode) {
        this.owner = owner;
        this.name = name;
        this.description = description;
        if (color != null) this.color = color;
        if (type != null) this.type = type;
        this.defaultCalendar = defaultCalendar;
        this.inviteCode = inviteCode;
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
