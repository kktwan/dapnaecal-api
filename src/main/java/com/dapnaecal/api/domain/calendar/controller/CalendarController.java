package com.dapnaecal.api.domain.calendar.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.entity.CalendarMember;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.calendar.repository.CalendarRepository;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Tag(name = "Calendar", description = "개인 · 공유 캘린더 CRUD 및 초대 참여")
@RestController
@RequestMapping("/api/v1/calendars")
@RequiredArgsConstructor
public class CalendarController {

    private final CalendarRepository calendarRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final UserRepository userRepository;
    private final SseNotificationService sseNotificationService;

    public record CalendarDto(
            Long id,
            String name,
            String color,
            String type,
            boolean visible,
            String inviteCode,
            boolean defaultCalendar,
            String role,
            List<String> members
    ) {}

    public record CreateCalendarRequest(
            @NotBlank String name,
            String color,
            String type
    ) {}

    @Operation(summary = "내 캘린더 목록 조회")
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<CalendarDto>> list(@AuthenticationPrincipal UserPrincipal principal) {
        List<CalendarMember> memberships = calendarMemberRepository.findAllByUserIdWithCalendar(principal.userId());
        List<Long> calIds = memberships.stream().map(cm -> cm.getCalendar().getId()).toList();
        Map<Long, List<String>> membersByCalId = calIds.isEmpty()
                ? Map.of()
                : calendarMemberRepository.findAllByCalendarIdInWithUser(calIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                cm -> cm.getCalendar().getId(),
                                Collectors.mapping(cm -> cm.getUser().getName(), Collectors.toList())
                        ));

        List<CalendarDto> result = memberships.stream()
                .map(cm -> new CalendarDto(
                        cm.getCalendar().getId(),
                        cm.getCalendar().getName(),
                        cm.getCustomColor() != null ? cm.getCustomColor() : cm.getCalendar().getColor(),
                        cm.getCalendar().getType(),
                        cm.isVisible(),
                        cm.getCalendar().getInviteCode(),
                        cm.getCalendar().isDefaultCalendar(),
                        cm.getRole(),
                        membersByCalId.getOrDefault(cm.getCalendar().getId(), List.of())
                ))
                .toList();
        return ApiResponse.ok(result);
    }

    @Operation(summary = "새 캘린더 생성")
    @PostMapping
    @Transactional
    public ApiResponse<CalendarDto> create(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateCalendarRequest req
    ) {
        User owner = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        String type = "SHARED".equalsIgnoreCase(req.type()) ? "SHARED" : "PERSONAL";
        String inviteCode = "SHARED".equals(type)
                ? "CAL-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase()
                : null;

        Calendar cal = calendarRepository.save(Calendar.builder()
                .owner(owner)
                .name(req.name().trim())
                .color(req.color() != null ? req.color() : "#3B82F6")
                .type(type)
                .inviteCode(inviteCode)
                .build());

        calendarMemberRepository.save(CalendarMember.builder()
                .calendar(cal)
                .user(owner)
                .role("OWNER")
                .build());

        return ApiResponse.ok(new CalendarDto(
                cal.getId(), cal.getName(), cal.getColor(), cal.getType(), true,
                cal.getInviteCode(), cal.isDefaultCalendar(), "OWNER", List.of(owner.getName())
        ));
    }

    @Operation(summary = "캘린더 표시 토글")
    @PatchMapping("/{id}/visibility")
    @Transactional
    public ApiResponse<Boolean> toggleVisibility(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        CalendarMember cm = calendarMemberRepository.findByCalendarIdAndUserId(id, principal.userId())
                .orElseThrow(() -> BusinessException.notFound("캘린더 권한이 없습니다."));
        cm.toggleVisible();
        return ApiResponse.ok(cm.isVisible());
    }

    @Operation(summary = "캘린더 삭제 또는 공유 캘린더 나가기")
    @DeleteMapping("/{id}")
    @Transactional
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id
    ) {
        CalendarMember cm = calendarMemberRepository.findByCalendarIdAndUserId(id, principal.userId())
                .orElseThrow(() -> BusinessException.notFound("캘린더를 찾을 수 없거나 권한이 없습니다."));
        Calendar cal = cm.getCalendar();
        if (cal.isDefaultCalendar()) {
            throw BusinessException.badRequest("기본 캘린더는 삭제할 수 없습니다.");
        }

        String calName = cal.getName();
        if ("OWNER".equals(cm.getRole())) {
            calendarRepository.delete(cal);
            sseNotificationService.pushToast(principal.userId(), "info", "캘린더 '" + calName + "'이 삭제되었습니다.");
        } else {
            calendarMemberRepository.delete(cm);
            sseNotificationService.pushToast(principal.userId(), "info", "공유 캘린더 '" + calName + "'에서 나갔습니다.");
        }
        sseNotificationService.pushSync(principal.userId(), "calendars");
        sseNotificationService.pushSync(principal.userId(), "events");
        return ApiResponse.ok(null);
    }

    @Operation(summary = "초대 코드로 공유 캘린더 참여")
    @PostMapping("/join/{inviteCode}")
    @Transactional
    public ApiResponse<CalendarDto> joinByInviteCode(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable String inviteCode
    ) {
        Calendar cal = calendarRepository.findByInviteCode(inviteCode)
                .orElseThrow(() -> BusinessException.notFound("유효하지 않은 초대 코드입니다."));
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));

        boolean isNewJoin = calendarMemberRepository.findByCalendarIdAndUserId(cal.getId(), user.getId()).isEmpty();
        CalendarMember member = calendarMemberRepository.findByCalendarIdAndUserId(cal.getId(), user.getId())
                .orElseGet(() -> calendarMemberRepository.save(CalendarMember.builder()
                        .calendar(cal).user(user).role("EDITOR").build()));

        List<CalendarMember> allMembers = calendarMemberRepository.findAllByCalendarIdWithUser(cal.getId());
        List<String> memberNames = allMembers.stream().map(m -> m.getUser().getName()).toList();

        if (isNewJoin) {
            for (CalendarMember m : allMembers) {
                Long targetUserId = m.getUser().getId();
                if (!targetUserId.equals(user.getId())) {
                    sseNotificationService.pushToast(
                            targetUserId, "success",
                            user.getName() + "님이 '" + cal.getName() + "' 공유 캘린더에 참여했습니다."
                    );
                    sseNotificationService.pushSync(targetUserId, "calendars");
                }
            }
        }

        return ApiResponse.ok(new CalendarDto(
                cal.getId(), cal.getName(), cal.getColor(), cal.getType(), true,
                cal.getInviteCode(), cal.isDefaultCalendar(), member.getRole(), memberNames
        ));
    }
}
