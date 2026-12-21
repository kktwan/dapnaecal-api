package com.dapnaecal.api.domain.event.scheduler;

import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.entity.EventReminder;
import com.dapnaecal.api.domain.event.repository.EventReminderRepository;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class EventReminderScheduler {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final EventReminderRepository eventReminderRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final SseNotificationService sseNotificationService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    @Transactional
    public void dispatchDueReminders() {
        OffsetDateTime now = OffsetDateTime.now();
        // 최대 24시간 전 알림까지 커버
        List<EventReminder> candidates = eventReminderRepository.findUnsentCandidates(
                now.minusMinutes(10),
                now.plusHours(25)
        );
        if (candidates.isEmpty()) return;

        for (EventReminder reminder : candidates) {
            Event event = reminder.getEvent();
            OffsetDateTime triggerAt = event.getStartAt().minusMinutes(reminder.getMinutesBefore());
            if (!now.isBefore(triggerAt)) {
                reminder.markSent(now);
                String prefix = formatMinutesBefore(reminder.getMinutesBefore());
                String timeText = event.isAllDay()
                        ? "종일"
                        : event.getStartAt().withOffsetSameInstant(ZoneOffset.ofHours(9)).format(HH_MM);
                String msg = "⏰ " + prefix + " '" + event.getTitle() + "' (" + timeText + ")"
                        + (event.getLocation() != null && !event.getLocation().isBlank() ? " · " + event.getLocation() : "");

                String targetUrl = "/calendar?eventId=" + event.getId();
                calendarMemberRepository.findAllByCalendarIdWithUser(event.getCalendar().getId())
                        .forEach(member -> sseNotificationService.pushToast(member.getUser().getId(), "info", msg, targetUrl));
                log.info("Dispatched reminder {} for event '{}' ({})", reminder.getId(), event.getTitle(), prefix);
            }
        }
    }

    private String formatMinutesBefore(int mins) {
        if (mins <= 0) return "지금 시작:";
        if (mins < 60) return mins + "분 후:";
        if (mins < 1440) return (mins / 60) + "시간 후:";
        return (mins / 1440) + "일 후:";
    }
}
