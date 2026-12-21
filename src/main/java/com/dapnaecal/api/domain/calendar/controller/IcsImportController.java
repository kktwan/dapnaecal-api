package com.dapnaecal.api.domain.calendar.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.repository.EventQueryRepository;
import com.dapnaecal.api.domain.event.repository.EventRepository;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Tag(name = "ICS Import", description = "아이폰(iCloud) · 삼성 · 구글 · 네이버 .ics 일정 가져오기")
@RestController
@RequestMapping("/api/v1/calendars")
@RequiredArgsConstructor
public class IcsImportController {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final DateTimeFormatter BASIC_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter BASIC_DATETIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

    private final CalendarMemberRepository calendarMemberRepository;
    private final UserRepository userRepository;
    private final EventRepository eventRepository;
    private final EventQueryRepository eventQueryRepository;
    private final SseNotificationService sseNotificationService;

    public record IcsImportRequest(String icsContent, String url) {}
    public record IcsImportResult(int imported, int skipped) {}

    @Operation(summary = ".ics 파일 또는 webcal/https URL로 일정 일괄 가져오기")
    @PostMapping("/{calendarId}/import-ics")
    @Transactional
    public ApiResponse<IcsImportResult> importIcs(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long calendarId,
            @RequestBody IcsImportRequest req
    ) {
        Calendar cal = calendarMemberRepository.findByCalendarIdAndUserId(calendarId, principal.userId())
                .orElseThrow(() -> BusinessException.forbidden("해당 캘린더에 일정을 가져올 권한이 없습니다."))
                .getCalendar();
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        String rawIcs = req.icsContent();
        if (!StringUtils.hasText(rawIcs) && StringUtils.hasText(req.url())) {
            rawIcs = fetchIcsFromUrl(req.url().trim());
        }
        if (!StringUtils.hasText(rawIcs) || !rawIcs.contains("BEGIN:VEVENT")) {
            throw BusinessException.badRequest("유효한 .ics 일정 데이터가 없습니다.");
        }

        List<ParsedVEvent> parsedEvents = parseIcs(rawIcs);
        if (parsedEvents.isEmpty()) {
            return ApiResponse.ok(new IcsImportResult(0, 0));
        }

        // 기존 일정과 (제목 + 시작시각) 중복 방지
        Set<String> existingKeys = new HashSet<>();
        for (Event e : eventQueryRepository.findByRangeAndFilter(List.of(cal.getId()), null, null, null)) {
            existingKeys.add(dedupKey(e.getTitle(), e.getStartAt()));
        }

        int imported = 0;
        int skipped = 0;
        for (ParsedVEvent pe : parsedEvents) {
            if (imported >= 500) break; // 안전 상한
            String key = dedupKey(pe.title(), pe.startAt());
            if (existingKeys.contains(key)) {
                skipped++;
                continue;
            }
            existingKeys.add(key);
            eventRepository.save(Event.builder()
                    .calendar(cal)
                    .creator(user)
                    .title(pe.title())
                    .description(pe.description())
                    .location(pe.location())
                    .startAt(pe.startAt())
                    .endAt(pe.endAt())
                    .allDay(pe.allDay())
                    .rrule(pe.rrule())
                    .source("MANUAL")
                    .build());
            imported++;
        }

        if (imported > 0) {
            sseNotificationService.pushSync(principal.userId(), "events");
        }
        return ApiResponse.ok(new IcsImportResult(imported, skipped));
    }

    private String dedupKey(String title, OffsetDateTime startAt) {
        return (title != null ? title.trim() : "") + "|" + (startAt != null ? startAt.toInstant().getEpochSecond() : 0L);
    }

    private String fetchIcsFromUrl(String inputUrl) {
        try {
            String normalized = inputUrl.replaceFirst("(?i)^webcal://", "https://");
            URI uri = URI.create(normalized);
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                throw BusinessException.badRequest("http/https 또는 webcal URL만 지원합니다.");
            }
            String host = uri.getHost();
            if (!StringUtils.hasText(host)) {
                throw BusinessException.badRequest("올바르지 않은 URL입니다.");
            }
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress()) {
                throw BusinessException.badRequest("허용되지 않는 호스트입니다.");
            }

            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(8))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "Dapnaecal/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw BusinessException.badRequest("URL에서 캘린더를 불러오지 못했습니다 (HTTP " + response.statusCode() + ").");
            }
            return response.body();
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Failed to fetch ICS URL '{}': {}", inputUrl, ex.getMessage());
            throw BusinessException.badRequest("캘린더 URL을 불러오는 중 오류가 발생했습니다.");
        }
    }

    private record ParsedVEvent(
            String title,
            String description,
            String location,
            OffsetDateTime startAt,
            OffsetDateTime endAt,
            boolean allDay,
            String rrule
    ) {}

    private List<ParsedVEvent> parseIcs(String raw) {
        // RFC 5545 line unfolding (\r\n or \n followed by space/tab)
        String unfolded = raw.replace("\r\n", "\n").replaceAll("\n[ \t]", "");
        String[] lines = unfolded.split("\n");

        List<ParsedVEvent> results = new ArrayList<>();
        boolean inEvent = false;
        String summary = null;
        String description = null;
        String location = null;
        String rrule = null;
        String dtStartRaw = null;
        String dtEndRaw = null;
        boolean allDay = false;

        for (String line : lines) {
            String trimmed = line.trim();
            if ("BEGIN:VEVENT".equalsIgnoreCase(trimmed)) {
                inEvent = true;
                summary = null;
                description = null;
                location = null;
                rrule = null;
                dtStartRaw = null;
                dtEndRaw = null;
                allDay = false;
                continue;
            }
            if ("END:VEVENT".equalsIgnoreCase(trimmed)) {
                if (inEvent && StringUtils.hasText(dtStartRaw)) {
                    try {
                        OffsetDateTime start = parseIcsDateTime(dtStartRaw, allDay, false);
                        OffsetDateTime end = StringUtils.hasText(dtEndRaw)
                                ? parseIcsDateTime(dtEndRaw, allDay, true)
                                : (allDay ? start.toLocalDate().atTime(23, 59).atOffset(KST) : start.plusHours(1));
                        if (end.isBefore(start)) {
                            end = allDay ? start.toLocalDate().atTime(23, 59).atOffset(KST) : start.plusHours(1);
                        }
                        String title = StringUtils.hasText(summary) ? unescapeIcs(summary) : "(제목 없음)";
                        if (title.length() > 150) title = title.substring(0, 150);
                        String loc = StringUtils.hasText(location) ? unescapeIcs(location) : null;
                        if (loc != null && loc.length() > 200) loc = loc.substring(0, 200);
                        String desc = StringUtils.hasText(description) ? unescapeIcs(description) : null;
                        if (rrule != null && rrule.length() > 250) rrule = rrule.substring(0, 250);

                        results.add(new ParsedVEvent(title, desc, loc, start, end, allDay, rrule));
                    } catch (Exception ex) {
                        log.debug("Skipping unparseable VEVENT: {}", ex.getMessage());
                    }
                }
                inEvent = false;
                continue;
            }
            if (!inEvent) continue;

            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String keyPart = line.substring(0, colon).toUpperCase(Locale.ROOT);
            String val = line.substring(colon + 1).trim();

            String propName = keyPart.contains(";") ? keyPart.substring(0, keyPart.indexOf(';')) : keyPart;
            switch (propName) {
                case "SUMMARY" -> summary = val;
                case "DESCRIPTION" -> description = val;
                case "LOCATION" -> location = val;
                case "RRULE" -> rrule = val;
                case "DTSTART" -> {
                    dtStartRaw = val;
                    if (keyPart.contains("VALUE=DATE") && !keyPart.contains("DATE-TIME")) {
                        allDay = true;
                    } else if (val.length() == 8 && val.chars().allMatch(Character::isDigit)) {
                        allDay = true;
                    }
                }
                case "DTEND" -> dtEndRaw = val;
                default -> {}
            }
        }
        return results;
    }

    private OffsetDateTime parseIcsDateTime(String val, boolean allDay, boolean isEnd) {
        if (allDay || (val.length() == 8 && val.chars().allMatch(Character::isDigit))) {
            LocalDate d = LocalDate.parse(val.substring(0, 8), BASIC_DATE);
            if (isEnd) {
                // ICS DTEND for all-day is exclusive
                d = d.minusDays(1);
                return d.atTime(23, 59).atOffset(KST);
            }
            return d.atStartOfDay().atOffset(KST);
        }
        if (val.endsWith("Z") && val.length() >= 16) {
            LocalDateTime utc = LocalDateTime.parse(val.substring(0, 15), BASIC_DATETIME);
            return utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST);
        }
        if (val.length() >= 15) {
            LocalDateTime local = LocalDateTime.parse(val.substring(0, 15), BASIC_DATETIME);
            return local.atOffset(KST);
        }
        return OffsetDateTime.parse(val).withOffsetSameInstant(KST);
    }

    private String unescapeIcs(String s) {
        return s.replace("\\n", "\n")
                .replace("\\N", "\n")
                .replace("\\,", ",")
                .replace("\\;", ";")
                .replace("\\\\", "\\")
                .trim();
    }
}
