package com.dapnaecal.api.domain.event.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.entity.EventComment;
import com.dapnaecal.api.domain.event.entity.EventReminder;
import com.dapnaecal.api.domain.event.repository.EventCommentRepository;
import com.dapnaecal.api.domain.event.repository.EventQueryRepository;
import com.dapnaecal.api.domain.event.repository.EventReminderRepository;
import com.dapnaecal.api.domain.event.repository.EventRepository;
import com.dapnaecal.api.domain.integration.service.GoogleCalendarSyncService;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Tag(name = "Event", description = "일정 CRUD (QueryDSL 기간·검색 조회) 및 댓글")
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventRepository eventRepository;
    private final EventQueryRepository eventQueryRepository;
    private final EventCommentRepository eventCommentRepository;
    private final EventReminderRepository eventReminderRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final UserRepository userRepository;
    private final SseNotificationService sseNotificationService;
    private final GoogleCalendarSyncService googleCalendarSyncService;

    public record CommentDto(Long id, String author, String content, OffsetDateTime createdAt) {}

    public record EventDto(
            Long id,
            Long calendarId,
            String title,
            String description,
            String location,
            Double lat,
            Double lng,
            OffsetDateTime startAt,
            OffsetDateTime endAt,
            boolean allDay,
            String rrule,
            String source,
            Integer reminderMinutes,
            List<CommentDto> comments
    ) {}

    public record SaveEventRequest(
            @NotNull Long calendarId,
            @NotBlank String title,
            String description,
            String location,
            Double lat,
            Double lng,
            @NotNull OffsetDateTime startAt,
            @NotNull OffsetDateTime endAt,
            boolean allDay,
            String rrule,
            String source,
            Integer reminderMinutes
    ) {}

    public record CommentRequest(@NotBlank String content) {}

    @Operation(summary = "일정 조회 (QueryDSL)")
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<EventDto>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(required = false) String q
    ) {
        List<Long> myCalendarIds = calendarMemberRepository.findAllByUserIdWithCalendar(principal.userId())
                .stream()
                .map(cm -> cm.getCalendar().getId())
                .toList();
        if (myCalendarIds.isEmpty()) {
            return ApiResponse.ok(List.of());
        }

        List<Event> events = eventQueryRepository.findByRangeAndFilter(myCalendarIds, from, to, q);
        List<Long> eventIds = events.stream().map(Event::getId).toList();
        Map<Long, List<CommentDto>> commentsByEvent = eventIds.isEmpty()
                ? Map.of()
                : eventCommentRepository.findByEventIdInWithUser(eventIds).stream()
                .collect(Collectors.groupingBy(
                        c -> c.getEvent().getId(),
                        Collectors.mapping(
                                c -> new CommentDto(c.getId(), c.getUser().getName(), c.getContent(), c.getCreatedAt()),
                                Collectors.toList()
                        )
                ));

        Map<Long, Integer> reminderByEvent = eventIds.isEmpty()
                ? Map.of()
                : eventReminderRepository.findAllByEventIdIn(eventIds).stream()
                .collect(Collectors.toMap(
                        r -> r.getEvent().getId(),
                        EventReminder::getMinutesBefore,
                        (a, b) -> a
                ));

        List<EventDto> dtos = events.stream()
                .map(e -> toDto(e, reminderByEvent.get(e.getId()), commentsByEvent.getOrDefault(e.getId(), List.of())))
                .toList();
        return ApiResponse.ok(dtos);
    }

    @Operation(summary = "일정 생성")
    @PostMapping
    @Transactional
    public ApiResponse<EventDto> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody SaveEventRequest req
    ) {
        Calendar cal = calendarMemberRepository.findByCalendarIdAndUserId(req.calendarId(), principal.userId())
                .orElseThrow(() -> BusinessException.forbidden("해당 캘린더에 일정을 추가할 권한이 없습니다."))
                .getCalendar();
        User creator = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        Event event = Event.builder()
                .calendar(cal)
                .creator(creator)
                .title(req.title().trim())
                .description(req.description())
                .location(req.location())
                .startAt(req.startAt())
                .endAt(req.endAt())
                .allDay(req.allDay())
                .rrule(req.rrule())
                .source(req.source() != null ? req.source() : "MANUAL")
                .build();

        if (req.lat() != null && req.lng() != null) {
            Map<String, Object> meta = new HashMap<>();
            meta.put("lat", req.lat());
            meta.put("lng", req.lng());
            event.update(cal, event.getTitle(), event.getDescription(), event.getLocation(),
                    event.getStartAt(), event.getEndAt(), event.isAllDay(), event.getRrule(), meta);
        }

        Event saved = eventRepository.save(event);
        googleCalendarSyncService.pushCreateToGoogle(principal.userId(), saved);
        if (req.reminderMinutes() != null && req.reminderMinutes() >= 0) {
            eventReminderRepository.save(EventReminder.builder()
                    .event(saved)
                    .minutesBefore(req.reminderMinutes())
                    .channel("APP")
                    .build());
        }
        notifyCalendarMembers(
                cal,
                principal.userId(),
                "success", "일정 '" + saved.getTitle() + "'이 등록되었습니다.",
                "info", "[" + cal.getName() + "] " + creator.getName() + "님이 '" + saved.getTitle() + "' 일정을 등록했습니다.",
                "/calendar?eventId=" + saved.getId()
        );
        return ApiResponse.ok(toDto(saved, req.reminderMinutes(), List.of()));
    }

    @Operation(summary = "일정 수정")
    @PutMapping("/{id}")
    @Transactional
    public ApiResponse<EventDto> update(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody SaveEventRequest req
    ) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("일정을 찾을 수 없습니다."));
        Calendar cal = calendarMemberRepository.findByCalendarIdAndUserId(req.calendarId(), principal.userId())
                .orElseThrow(() -> BusinessException.forbidden("수정 권한이 없습니다."))
                .getCalendar();
        User editor = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        Map<String, Object> meta = event.getMetadata() != null ? new HashMap<>(event.getMetadata()) : new HashMap<>();
        if (req.lat() != null && req.lng() != null) {
            meta.put("lat", req.lat());
            meta.put("lng", req.lng());
        }

        event.update(
                cal,
                req.title().trim(),
                req.description(),
                req.location(),
                req.startAt(),
                req.endAt(),
                req.allDay(),
                req.rrule(),
                meta
        );
        eventReminderRepository.deleteAllByEventId(event.getId());
        googleCalendarSyncService.pushUpdateToGoogle(principal.userId(), event);
        if (req.reminderMinutes() != null && req.reminderMinutes() >= 0) {
            eventReminderRepository.save(EventReminder.builder()
                    .event(event)
                    .minutesBefore(req.reminderMinutes())
                    .channel("APP")
                    .build());
        }
        notifyCalendarMembers(
                cal,
                principal.userId(),
                "success", "일정 '" + event.getTitle() + "'이 수정되었습니다.",
                "info", "[" + cal.getName() + "] " + editor.getName() + "님이 '" + event.getTitle() + "' 일정을 수정했습니다.",
                "/calendar?eventId=" + event.getId()
        );
        return ApiResponse.ok(toDto(event, req.reminderMinutes(), List.of()));
    }

    @Operation(summary = "일정 삭제")
    @DeleteMapping("/{id}")
    @Transactional
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("일정을 찾을 수 없습니다."));
        Calendar cal = calendarMemberRepository.findByCalendarIdAndUserId(event.getCalendar().getId(), principal.userId())
                .orElseThrow(() -> BusinessException.forbidden("삭제 권한이 없습니다."))
                .getCalendar();
        User actor = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        String title = event.getTitle();
        googleCalendarSyncService.pushDeleteFromGoogle(principal.userId(), event);
        eventRepository.delete(event);
        notifyCalendarMembers(
                cal,
                principal.userId(),
                "info", "일정 '" + title + "'이 삭제되었습니다.",
                "info", "[" + cal.getName() + "] " + actor.getName() + "님이 '" + title + "' 일정을 삭제했습니다.",
                "/calendar"
        );
        return ApiResponse.ok();
    }

    @Operation(summary = "일정 댓글 등록")
    @PostMapping("/{id}/comments")
    @Transactional
    public ApiResponse<CommentDto> addComment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody CommentRequest req
    ) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> BusinessException.notFound("일정을 찾을 수 없습니다."));
        Calendar cal = calendarMemberRepository.findByCalendarIdAndUserId(event.getCalendar().getId(), principal.userId())
                .orElseThrow(() -> BusinessException.forbidden("댓글 작성 권한이 없습니다."))
                .getCalendar();
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        String content = req.content().trim();
        EventComment saved = eventCommentRepository.save(EventComment.builder()
                .event(event)
                .user(user)
                .content(content)
                .build());

        String preview = content.length() > 28 ? content.substring(0, 28) + "…" : content;
        notifyCalendarMembers(
                cal,
                principal.userId(),
                null, null,
                "info", "💬 [" + cal.getName() + "] " + user.getName() + "님 · '" + event.getTitle() + "': " + preview,
                "/calendar?eventId=" + event.getId()
        );

        return ApiResponse.ok(new CommentDto(saved.getId(), user.getName(), saved.getContent(), saved.getCreatedAt()));
    }

    private void notifyCalendarMembers(
            Calendar cal,
            Long actorUserId,
            String actorToastType,
            String actorMessage,
            String otherToastType,
            String otherMessage,
            String targetUrl
    ) {
        if (actorMessage != null) {
            sseNotificationService.pushToast(actorUserId, actorToastType, actorMessage, targetUrl);
        }
        sseNotificationService.pushSync(actorUserId, "events");

        if (!"SHARED".equals(cal.getType())) {
            return;
        }
        calendarMemberRepository.findAllByCalendarIdWithUser(cal.getId()).forEach(member -> {
            Long targetId = member.getUser().getId();
            if (!targetId.equals(actorUserId)) {
                if (otherMessage != null) {
                    sseNotificationService.pushToast(targetId, otherToastType, otherMessage, targetUrl);
                }
                sseNotificationService.pushSync(targetId, "events");
            }
        });
    }

    private EventDto toDto(Event e, Integer reminderMinutes, List<CommentDto> comments) {
        ZoneOffset kst = ZoneOffset.ofHours(9);
        Map<String, Object> meta = e.getMetadata();
        Double lat = meta != null && meta.get("lat") instanceof Number n ? n.doubleValue() : null;
        Double lng = meta != null && meta.get("lng") instanceof Number n ? n.doubleValue() : null;
        return new EventDto(
                e.getId(),
                e.getCalendar().getId(),
                e.getTitle(),
                e.getDescription(),
                e.getLocation(),
                lat,
                lng,
                e.getStartAt() != null ? e.getStartAt().withOffsetSameInstant(kst) : null,
                e.getEndAt() != null ? e.getEndAt().withOffsetSameInstant(kst) : null,
                e.isAllDay(),
                e.getRrule(),
                e.getSource(),
                reminderMinutes,
                comments
        );
    }
}
