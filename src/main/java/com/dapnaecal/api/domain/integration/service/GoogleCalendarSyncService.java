package com.dapnaecal.api.domain.integration.service;

import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.domain.auth.client.GoogleOAuthFeignClient;
import com.dapnaecal.api.domain.auth.client.GoogleTokenFeignClient;
import com.dapnaecal.api.domain.auth.config.OAuthProperties;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.entity.CalendarMember;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.calendar.repository.CalendarRepository;
import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.repository.EventRepository;
import com.dapnaecal.api.domain.integration.client.GoogleCalendarFeignClient;
import com.dapnaecal.api.domain.integration.entity.GoogleCalendarToken;
import com.dapnaecal.api.domain.integration.repository.GoogleCalendarTokenRepository;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleCalendarSyncService {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);
    private static final String GOOGLE_CAL_NAME = "Google 캘린더";
    private static final String GOOGLE_CAL_COLOR = "#4285F4";

    private final OAuthProperties oauthProperties;
    private final GoogleTokenFeignClient googleTokenClient;
    private final GoogleOAuthFeignClient googleUserClient;
    private final GoogleCalendarFeignClient googleCalendarClient;
    private final GoogleCalendarTokenRepository tokenRepository;
    private final CalendarRepository calendarRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final SseNotificationService sseNotificationService;

    public record SyncStatus(boolean connected, String googleEmail, Long calendarId, OffsetDateTime lastSyncedAt) {}
    public record SyncResult(int imported, int updated, int deleted, String googleEmail) {}

    public String getAuthorizeUrl() {
        var cfg = oauthProperties.google();
        if (!StringUtils.hasText(cfg.clientId())) {
            throw BusinessException.badRequest("GOOGLE_CLIENT_ID가 설정되지 않았습니다.");
        }
        return UriComponentsBuilder.fromUriString("https://accounts.google.com/o/oauth2/v2/auth")
                .queryParam("client_id", cfg.clientId())
                .queryParam("redirect_uri", cfg.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", "openid email profile https://www.googleapis.com/auth/calendar")
                .queryParam("access_type", "offline")
                .queryParam("prompt", "consent")
                .queryParam("state", "calendar_sync")
                .build()
                .encode()
                .toUriString();
    }

    @Transactional(readOnly = true)
    public SyncStatus getStatus(Long userId) {
        return tokenRepository.findByUserIdWithCalendar(userId)
                .map(t -> new SyncStatus(
                        true,
                        t.getGoogleEmail(),
                        t.getCalendar() != null ? t.getCalendar().getId() : null,
                        t.getLastSyncedAt()
                ))
                .orElse(new SyncStatus(false, null, null, null));
    }

    @Transactional
    public SyncResult connectAndSync(Long userId, String code) {
        var cfg = oauthProperties.google();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", cfg.clientId());
        form.add("client_secret", cfg.clientSecret());
        form.add("redirect_uri", cfg.redirectUri());
        form.add("code", code);

        Map<String, Object> tokenRes;
        try {
            tokenRes = googleTokenClient.exchangeToken(form);
        } catch (Exception ex) {
            log.error("Google Calendar OAuth token exchange failed: {}", ex.getMessage());
            throw BusinessException.unauthorized("구글 캘린더 인증 토큰 교환에 실패했습니다.");
        }

        String accessToken = String.valueOf(tokenRes.get("access_token"));
        String refreshToken = tokenRes.get("refresh_token") != null ? String.valueOf(tokenRes.get("refresh_token")) : null;
        long expiresIn = tokenRes.get("expires_in") instanceof Number n ? n.longValue() : 3600L;
        OffsetDateTime expiresAt = OffsetDateTime.now().plusSeconds(expiresIn);

        String googleEmail = null;
        try {
            Map<String, Object> profile = googleUserClient.getUserProfile("Bearer " + accessToken);
            if (profile != null && profile.get("email") != null) {
                googleEmail = String.valueOf(profile.get("email"));
            }
        } catch (Exception ex) {
            log.warn("Failed to fetch google profile email: {}", ex.getMessage());
        }

        GoogleCalendarToken existing = tokenRepository.findByUserIdWithCalendar(userId).orElse(null);
        Calendar linkedCalendar = existing != null && existing.getCalendar() != null
                ? existing.getCalendar()
                : ensureGoogleCalendar(user);

        if (existing != null) {
            existing.updateTokens(googleEmail, linkedCalendar, accessToken, refreshToken, expiresAt);
        } else {
            tokenRepository.save(GoogleCalendarToken.builder()
                    .user(user)
                    .googleEmail(googleEmail)
                    .calendar(linkedCalendar)
                    .accessToken(accessToken)
                    .refreshToken(refreshToken)
                    .expiresAt(expiresAt)
                    .build());
        }

        return syncFromGoogle(userId);
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public SyncResult syncFromGoogle(Long userId) {
        GoogleCalendarToken token = tokenRepository.findByUserIdWithCalendar(userId)
                .orElseThrow(() -> BusinessException.badRequest("구글 캘린더가 연결되어 있지 않습니다."));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        Calendar targetCalendar = token.getCalendar();
        if (targetCalendar == null) {
            targetCalendar = ensureGoogleCalendar(user);
            token.updateTokens(token.getGoogleEmail(), targetCalendar, token.getAccessToken(), token.getRefreshToken(), token.getExpiresAt());
        }

        String accessToken = ensureValidAccessToken(token);
        OffsetDateTime now = OffsetDateTime.now(KST);
        String timeMin = now.minusDays(30).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String timeMax = now.plusDays(120).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        Map<String, Object> response;
        try {
            response = googleCalendarClient.listPrimaryEvents("Bearer " + accessToken, timeMin, timeMax, true, 250);
        } catch (Exception ex) {
            log.error("Google Calendar list events failed for user {}: {}", userId, ex.getMessage());
            throw BusinessException.badRequest("구글 캘린더 일정을 불러오지 못했습니다. Google Cloud Console에서 Google Calendar API가 활성화되어 있는지 확인해 주세요.");
        }

        List<Map<String, Object>> items = response != null && response.get("items") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : List.of();

        Set<String> seenGoogleIds = new HashSet<>();
        int imported = 0;
        int updated = 0;
        int deleted = 0;

        for (Map<String, Object> item : items) {
            String status = String.valueOf(item.getOrDefault("status", "confirmed"));
            String googleId = item.get("id") != null ? String.valueOf(item.get("id")) : null;
            if (!StringUtils.hasText(googleId)) continue;

            if ("cancelled".equalsIgnoreCase(status)) {
                Optional<Event> existing = eventRepository.findByCalendarIdAndGoogleEventId(targetCalendar.getId(), googleId);
                if (existing.isPresent()) {
                    eventRepository.delete(existing.get());
                    deleted++;
                }
                continue;
            }

            Map<String, Object> startObj = item.get("start") instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
            Map<String, Object> endObj = item.get("end") instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
            if (startObj == null || endObj == null) continue;

            boolean allDay = startObj.get("date") != null && startObj.get("dateTime") == null;
            OffsetDateTime startAt;
            OffsetDateTime endAt;
            try {
                if (allDay) {
                    LocalDate sDate = LocalDate.parse(String.valueOf(startObj.get("date")));
                    LocalDate eDateRaw = LocalDate.parse(String.valueOf(endObj.get("date")));
                    LocalDate eDate = eDateRaw.isAfter(sDate) ? eDateRaw.minusDays(1) : sDate;
                    startAt = sDate.atStartOfDay().atOffset(KST);
                    endAt = eDate.atTime(23, 59).atOffset(KST);
                } else {
                    startAt = OffsetDateTime.parse(String.valueOf(startObj.get("dateTime"))).withOffsetSameInstant(KST);
                    endAt = OffsetDateTime.parse(String.valueOf(endObj.get("dateTime"))).withOffsetSameInstant(KST);
                }
            } catch (Exception ex) {
                log.debug("Skipping unparseable Google event {}: {}", googleId, ex.getMessage());
                continue;
            }

            seenGoogleIds.add(googleId);
            String title = StringUtils.hasText(String.valueOf(item.getOrDefault("summary", "")))
                    ? String.valueOf(item.get("summary")).trim()
                    : "(제목 없음)";
            if (title.length() > 150) title = title.substring(0, 150);
            String description = item.get("description") != null ? String.valueOf(item.get("description")) : null;
            String location = item.get("location") != null ? String.valueOf(item.get("location")) : null;
            if (location != null && location.length() > 200) location = location.substring(0, 200);

            Optional<Event> existingOpt = eventRepository.findByCalendarIdAndGoogleEventId(targetCalendar.getId(), googleId);
            if (existingOpt.isPresent()) {
                Event existing = existingOpt.get();
                existing.update(targetCalendar, title, description, location, startAt, endAt, allDay, existing.getRrule(), existing.getMetadata());
                updated++;
            } else {
                Event created = Event.builder()
                        .calendar(targetCalendar)
                        .creator(user)
                        .title(title)
                        .description(description)
                        .location(location)
                        .startAt(startAt)
                        .endAt(endAt)
                        .allDay(allDay)
                        .source("MANUAL")
                        .build();
                created.setGoogleEventId(googleId);
                eventRepository.save(created);
                imported++;
            }
        }

        // 동기화 기간 내 구글에서 삭제된 일정 정리
        OffsetDateTime rangeMin = now.minusDays(30);
        OffsetDateTime rangeMax = now.plusDays(120);
        for (Event localEv : eventRepository.findAllByCalendarIdAndGoogleEventIdIsNotNull(targetCalendar.getId())) {
            if (!seenGoogleIds.contains(localEv.getGoogleEventId())
                    && !localEv.getStartAt().isBefore(rangeMin)
                    && !localEv.getStartAt().isAfter(rangeMax)) {
                eventRepository.delete(localEv);
                deleted++;
            }
        }

        token.markSynced(OffsetDateTime.now());
        if (imported + updated + deleted > 0) {
            sseNotificationService.pushSync(userId, "calendars");
            sseNotificationService.pushSync(userId, "events");
        }
        return new SyncResult(imported, updated, deleted, token.getGoogleEmail());
    }

    /** 연동된 모든 사용자의 Google 캘린더를 5분마다 자동 백그라운드 동기화 */
    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void scheduledAutoSyncAll() {
        List<GoogleCalendarToken> tokens = tokenRepository.findAll();
        for (GoogleCalendarToken token : tokens) {
            Long userId = token.getUser().getId();
            try {
                SyncResult res = syncFromGoogle(userId);
                if (res.imported() + res.updated() + res.deleted() > 0) {
                    log.info("Auto-synced Google Calendar for user {}: +{} ~{} -{}",
                            userId, res.imported(), res.updated(), res.deleted());
                }
            } catch (Exception ex) {
                log.warn("Auto-sync Google Calendar failed for user {}: {}", userId, ex.getMessage());
            }
        }
    }

    @Transactional
    public void disconnect(Long userId) {
        tokenRepository.deleteByUserId(userId);
    }

    /** 답내캘 -> 구글 캘린더 생성 반영 */
    public void pushCreateToGoogle(Long userId, Event event) {
        tokenRepository.findByUserIdWithCalendar(userId).ifPresent(token -> {
            if (token.getCalendar() == null || !token.getCalendar().getId().equals(event.getCalendar().getId())) {
                return;
            }
            try {
                String accessToken = ensureValidAccessToken(token);
                Map<String, Object> created = googleCalendarClient.createPrimaryEvent(
                        "Bearer " + accessToken,
                        toGoogleEventBody(event)
                );
                if (created != null && created.get("id") != null) {
                    event.setGoogleEventId(String.valueOf(created.get("id")));
                }
            } catch (Exception ex) {
                log.warn("Failed to push new event {} to Google Calendar: {}", event.getId(), ex.getMessage());
            }
        });
    }

    /** 답내캘 -> 구글 캘린더 수정 반영 (드래그 이동 포함) */
    public void pushUpdateToGoogle(Long userId, Event event) {
        tokenRepository.findByUserIdWithCalendar(userId).ifPresent(token -> {
            if (token.getCalendar() == null || !token.getCalendar().getId().equals(event.getCalendar().getId())) {
                return;
            }
            try {
                String accessToken = ensureValidAccessToken(token);
                if (StringUtils.hasText(event.getGoogleEventId())) {
                    googleCalendarClient.updatePrimaryEvent(
                            "Bearer " + accessToken,
                            event.getGoogleEventId(),
                            toGoogleEventBody(event)
                    );
                } else {
                    Map<String, Object> created = googleCalendarClient.createPrimaryEvent(
                            "Bearer " + accessToken,
                            toGoogleEventBody(event)
                    );
                    if (created != null && created.get("id") != null) {
                        event.setGoogleEventId(String.valueOf(created.get("id")));
                    }
                }
            } catch (Exception ex) {
                log.warn("Failed to push updated event {} to Google Calendar: {}", event.getId(), ex.getMessage());
            }
        });
    }

    /** 답내캘 -> 구글 캘린더 삭제 반영 */
    public void pushDeleteFromGoogle(Long userId, Event event) {
        if (!StringUtils.hasText(event.getGoogleEventId())) return;
        tokenRepository.findByUserIdWithCalendar(userId).ifPresent(token -> {
            if (token.getCalendar() == null || !token.getCalendar().getId().equals(event.getCalendar().getId())) {
                return;
            }
            try {
                String accessToken = ensureValidAccessToken(token);
                googleCalendarClient.deletePrimaryEvent("Bearer " + accessToken, event.getGoogleEventId());
            } catch (Exception ex) {
                log.warn("Failed to delete event {} from Google Calendar: {}", event.getGoogleEventId(), ex.getMessage());
            }
        });
    }

    private Calendar ensureGoogleCalendar(User user) {
        return calendarMemberRepository.findAllByUserIdWithCalendar(user.getId())
                .stream()
                .map(CalendarMember::getCalendar)
                .filter(c -> GOOGLE_CAL_NAME.equals(c.getName()) && "PERSONAL".equals(c.getType()))
                .findFirst()
                .orElseGet(() -> {
                    Calendar cal = calendarRepository.save(Calendar.builder()
                            .owner(user)
                            .name(GOOGLE_CAL_NAME)
                            .color(GOOGLE_CAL_COLOR)
                            .type("PERSONAL")
                            .build());
                    calendarMemberRepository.save(CalendarMember.builder()
                            .calendar(cal)
                            .user(user)
                            .role("OWNER")
                            .build());
                    return cal;
                });
    }

    private String ensureValidAccessToken(GoogleCalendarToken token) {
        if (token.getExpiresAt().isAfter(OffsetDateTime.now().plusMinutes(2))) {
            return token.getAccessToken();
        }
        if (!StringUtils.hasText(token.getRefreshToken())) {
            throw BusinessException.unauthorized("구글 캘린더 인증이 만료되었습니다. 다시 연결해 주세요.");
        }
        var cfg = oauthProperties.google();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("client_id", cfg.clientId());
        form.add("client_secret", cfg.clientSecret());
        form.add("refresh_token", token.getRefreshToken());

        Map<String, Object> refreshed = googleTokenClient.exchangeToken(form);
        String newAccess = String.valueOf(refreshed.get("access_token"));
        long expiresIn = refreshed.get("expires_in") instanceof Number n ? n.longValue() : 3600L;
        token.updateTokens(token.getGoogleEmail(), token.getCalendar(), newAccess, null, OffsetDateTime.now().plusSeconds(expiresIn));
        return newAccess;
    }

    private Map<String, Object> toGoogleEventBody(Event event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("summary", event.getTitle());
        if (StringUtils.hasText(event.getDescription())) {
            body.put("description", event.getDescription());
        }
        if (StringUtils.hasText(event.getLocation())) {
            body.put("location", event.getLocation());
        }
        if (event.isAllDay()) {
            LocalDate startDate = event.getStartAt().withOffsetSameInstant(KST).toLocalDate();
            LocalDate endDate = event.getEndAt().withOffsetSameInstant(KST).toLocalDate();
            body.put("start", Map.of("date", startDate.toString()));
            body.put("end", Map.of("date", endDate.plusDays(1).toString()));
        } else {
            body.put("start", Map.of(
                    "dateTime", event.getStartAt().withOffsetSameInstant(KST).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                    "timeZone", "Asia/Seoul"
            ));
            body.put("end", Map.of(
                    "dateTime", event.getEndAt().withOffsetSameInstant(KST).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                    "timeZone", "Asia/Seoul"
            ));
        }
        return body;
    }
}
