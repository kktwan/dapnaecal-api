package com.dapnaecal.api.domain.ai.service;

import com.dapnaecal.api.domain.ai.dto.ParsedScheduleResponse;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class KoreanScheduleRuleParser {

    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})월\\s*(\\d{1,2})일");
    private static final Pattern TIME_PATTERN = Pattern.compile("(오전|오후|저녁|아침|낮)?\\s*(\\d{1,2})시(?:\\s*(\\d{1,2})분|(\\s*반))?");
    private static final Pattern DURATION_HOURS = Pattern.compile("(\\d{1,2})시간");
    private static final Pattern LOCATION_PATTERN = Pattern.compile("([가-힣A-Za-z0-9\\s]{2,20})(?:에서|@)");

    private static final Map<String, DayOfWeek> KOR_DAYS = Map.of(
            "월", DayOfWeek.MONDAY,
            "화", DayOfWeek.TUESDAY,
            "수", DayOfWeek.WEDNESDAY,
            "목", DayOfWeek.THURSDAY,
            "금", DayOfWeek.FRIDAY,
            "토", DayOfWeek.SATURDAY,
            "일", DayOfWeek.SUNDAY
    );

    public ParsedScheduleResponse parse(String rawText, ZoneId zoneId) {
        ZonedDateTime now = ZonedDateTime.now(zoneId);
        LocalDate date = now.toLocalDate();
        boolean allDay = true;
        LocalTime startTime = LocalTime.of(9, 0);
        int durationMinutes = 60;
        String rrule = null;
        String location = null;

        if (rawText.contains("모레")) {
            date = date.plusDays(2);
        } else if (rawText.contains("내일")) {
            date = date.plusDays(1);
        } else {
            Matcher md = MONTH_DAY.matcher(rawText);
            if (md.find()) {
                int m = Integer.parseInt(md.group(1));
                int d = Integer.parseInt(md.group(2));
                date = LocalDate.of(date.getYear(), m, Math.min(d, YearMonth.of(date.getYear(), m).lengthOfMonth()));
            } else {
                for (var entry : KOR_DAYS.entrySet()) {
                    if (rawText.contains(entry.getKey() + "요일")) {
                        int diff = entry.getValue().getValue() - date.getDayOfWeek().getValue();
                        if (rawText.contains("다음주") || rawText.contains("다음 주")) {
                            diff += 7;
                        } else if (diff <= 0) {
                            diff += 7;
                        }
                        date = date.plusDays(diff);
                        break;
                    }
                }
            }
        }

        Matcher tm = TIME_PATTERN.matcher(rawText);
        if (tm.find()) {
            allDay = false;
            String meridiem = tm.group(1);
            int hour = Integer.parseInt(tm.group(2));
            int minute = tm.group(3) != null ? Integer.parseInt(tm.group(3)) : (tm.group(4) != null ? 30 : 0);
            if (("오후".equals(meridiem) || "저녁".equals(meridiem)) && hour < 12) {
                hour += 12;
            }
            startTime = LocalTime.of(Math.min(hour, 23), Math.min(minute, 59));
        }

        Matcher dur = DURATION_HOURS.matcher(rawText);
        if (dur.find()) {
            durationMinutes = Integer.parseInt(dur.group(1)) * 60;
        }

        if (rawText.contains("매주")) {
            rrule = "FREQ=WEEKLY";
        } else if (rawText.contains("매일")) {
            rrule = "FREQ=DAILY";
        } else if (rawText.contains("매월") || rawText.contains("매달")) {
            rrule = "FREQ=MONTHLY";
        }

        Matcher loc = LOCATION_PATTERN.matcher(rawText);
        if (loc.find()) {
            location = loc.group(1).trim();
        }

        String cleanedTitle = rawText
                .replaceAll("(오늘|내일|모레|글피|이번\\s?주|다음\\s?주|매주|매일|매월|매달)", "")
                .replaceAll("\\d{1,2}월\\s*\\d{1,2}일(에)?", "")
                .replaceAll("[월화수목금토일]요일(에)?", "")
                .replaceAll("(오전|오후|저녁|아침|낮)?\\s*\\d{1,2}시(?:\\s*\\d{1,2}분|\\s*반)?(에|부터|까지)?", "")
                .replaceAll("\\d{1,2}시간", "")
                .replaceAll("(제목으로|이름으로|일정으로)", "")
                .replaceAll("(커플|공유|업무|개인|구글|내)?\\s*(공유\\s*)?캘린더(에|로)?", "")
                .replaceAll("일정\\s*(추가해줘|추가|등록해줘|등록|잡아줘|넣어줘)", "")
                .replaceAll("(추가해줘|등록해줘|잡아줘|넣어줘)$", "")
                .replaceAll("\\s+", " ")
                .trim();

        if (cleanedTitle.isEmpty()) {
            cleanedTitle = rawText.trim();
        }

        OffsetDateTime startAt = ZonedDateTime.of(date, startTime, zoneId).toOffsetDateTime();
        OffsetDateTime endAt = allDay
                ? ZonedDateTime.of(date, LocalTime.of(23, 59), zoneId).toOffsetDateTime()
                : startAt.plusMinutes(durationMinutes);

        return new ParsedScheduleResponse(
                cleanedTitle,
                startAt,
                endAt,
                allDay,
                location,
                rrule,
                allDay ? null : 0,
                "RULE_FALLBACK"
        );
    }
}
