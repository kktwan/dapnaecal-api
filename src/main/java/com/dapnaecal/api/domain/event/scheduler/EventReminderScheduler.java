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

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class EventReminderScheduler {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, DayOfWeek> BYDAY_MAP = Map.of(
            "MO", DayOfWeek.MONDAY,
            "TU", DayOfWeek.TUESDAY,
            "WE", DayOfWeek.WEDNESDAY,
            "TH", DayOfWeek.THURSDAY,
            "FR", DayOfWeek.FRIDAY,
            "SA", DayOfWeek.SATURDAY,
            "SU", DayOfWeek.SUNDAY
    );

    private final EventReminderRepository eventReminderRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final SseNotificationService sseNotificationService;

    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    @Transactional
    public void dispatchDueReminders() {
        OffsetDateTime now = OffsetDateTime.now(KST);

        // 1. 일반(단발성) 일정 알림
        List<EventReminder> candidates = eventReminderRepository.findUnsentCandidates(
                now.minusMinutes(10),
                now.plusHours(25)
        );
        for (EventReminder reminder : candidates) {
            Event event = reminder.getEvent();
            OffsetDateTime triggerAt = event.getStartAt().minusMinutes(reminder.getMinutesBefore());
            if (!now.isBefore(triggerAt)) {
                reminder.markSent(now);
                sendReminderPush(event, reminder.getMinutesBefore(), event.getStartAt(), false);
                log.info("Dispatched reminder {} for event '{}'", reminder.getId(), event.getTitle());
            }
        }

        // 2. 반복 일정 알림 (DAILY / WEEKLY / MONTHLY / YEARLY)
        List<EventReminder> recurringList = eventReminderRepository.findRecurringReminders();
        LocalDate todayKst = now.toLocalDate();
        for (EventReminder reminder : recurringList) {
            Event event = reminder.getEvent();
            OffsetDateTime baseStart = event.getStartAt().withOffsetSameInstant(KST);
            LocalDate baseDate = baseStart.toLocalDate();
            LocalTime baseTime = baseStart.toLocalTime();

            // 하루 전(1440분) 알림까지 커버하기 위해 오늘·내일 발생 회차 체크
            for (int offsetDays = 0; offsetDays <= 1; offsetDays++) {
                LocalDate candidateDate = todayKst.plusDays(offsetDays);
                if (candidateDate.isBefore(baseDate)) continue;
                if (!matchesRrule(event.getRrule(), baseDate, candidateDate)) continue;

                OffsetDateTime occStart = candidateDate.atTime(baseTime).atOffset(KST);
                OffsetDateTime triggerAt = occStart.minusMinutes(reminder.getMinutesBefore());

                boolean dueNow = !now.isBefore(triggerAt) && !now.isAfter(occStart.plusMinutes(10));
                boolean notSentForThisOcc = reminder.getSentAt() == null
                        || reminder.getSentAt().isBefore(triggerAt);

                if (dueNow && notSentForThisOcc) {
                    reminder.markSent(now);
                    sendReminderPush(event, reminder.getMinutesBefore(), occStart, true);
                    log.info("Dispatched recurring reminder {} for event '{}' ({})",
                            reminder.getId(), event.getTitle(), candidateDate);
                    break;
                }
            }
        }
    }

    private void sendReminderPush(Event event, int minutesBefore, OffsetDateTime occStart, boolean recurring) {
        String prefix = formatMinutesBefore(minutesBefore);
        String timeText = event.isAllDay()
                ? "종일"
                : occStart.withOffsetSameInstant(KST).format(HH_MM);
        String icon = recurring ? "🔁 " : "⏰ ";
        String msg = icon + prefix + " '" + event.getTitle() + "' (" + timeText + ")"
                + (event.getLocation() != null && !event.getLocation().isBlank() ? " · " + event.getLocation() : "");
        String targetUrl = "/calendar?eventId=" + event.getId();

        calendarMemberRepository.findAllByCalendarIdWithUser(event.getCalendar().getId())
                .forEach(member -> sseNotificationService.pushToast(member.getUser().getId(), "info", msg, targetUrl));
    }

    private boolean matchesRrule(String rruleRaw, LocalDate baseDate, LocalDate targetDate) {
        if (rruleRaw == null || rruleRaw.isBlank()) return false;
        String upper = rruleRaw.toUpperCase(Locale.ROOT);
        if (upper.contains("FREQ=DAILY")) {
            return true;
        }
        if (upper.contains("FREQ=WEEKLY")) {
            int idx = upper.indexOf("BYDAY=");
            if (idx >= 0) {
                String rest = upper.substring(idx + 6);
                int semi = rest.indexOf(';');
                String daysPart = semi >= 0 ? rest.substring(0, semi) : rest;
                for (String code : daysPart.split(",")) {
                    DayOfWeek dow = BYDAY_MAP.get(code.trim());
                    if (dow != null && dow == targetDate.getDayOfWeek()) {
                        return true;
                    }
                }
                return false;
            }
            return targetDate.getDayOfWeek() == baseDate.getDayOfWeek();
        }
        if (upper.contains("FREQ=MONTHLY")) {
            int targetDay = Math.min(baseDate.getDayOfMonth(), targetDate.lengthOfMonth());
            return targetDate.getDayOfMonth() == targetDay;
        }
        if (upper.contains("FREQ=YEARLY")) {
            return targetDate.getMonth() == baseDate.getMonth()
                    && targetDate.getDayOfMonth() == Math.min(baseDate.getDayOfMonth(), targetDate.lengthOfMonth());
        }
        return false;
    }

    private String formatMinutesBefore(int mins) {
        if (mins <= 0) return "지금 시작:";
        if (mins < 60) return mins + "분 후:";
        if (mins < 1440) return (mins / 60) + "시간 후:";
        return (mins / 1440) + "일 후:";
    }
}
