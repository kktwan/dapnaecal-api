package com.dapnaecal.api.domain.event.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Entity
@Table(name = "event_reminders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventReminder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(name = "minutes_before", nullable = false)
    private int minutesBefore;

    @Column(nullable = false, length = 20)
    private String channel = "APP";

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    @Builder
    public EventReminder(Event event, int minutesBefore, String channel) {
        this.event = event;
        this.minutesBefore = minutesBefore;
        if (channel != null) this.channel = channel;
    }

    public void markSent(OffsetDateTime when) {
        this.sentAt = when;
    }
}
