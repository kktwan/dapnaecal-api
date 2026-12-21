package com.dapnaecal.api.domain.calendar.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.entity.CalendarMember;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.calendar.repository.CalendarRepository;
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
import java.util.UUID;

@Tag(name = "Calendar", description = "개인 · 공유 캘린더 CRUD 및 초대 참여")
@RestController
@RequestMapping("/api/v1/calendars")
@RequiredArgsConstructor
public class CalendarController {

    private final CalendarRepository calendarRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final UserRepository userRepository;

    public record CalendarDto(
            Long id,
            String name,
            String color,
            String type,
            boolean visible,
            String inviteCode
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
        List<CalendarDto> result = calendarMemberRepository.findAllByUserIdWithCalendar(principal.userId())
                .stream()
                .map(cm -> new CalendarDto(
                        cm.getCalendar().getId(),
                        cm.getCalendar().getName(),
                        cm.getCustomColor() != null ? cm.getCustomColor() : cm.getCalendar().getColor(),
                        cm.getCalendar().getType(),
                        cm.isVisible(),
                        cm.getCalendar().getInviteCode()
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

        return ApiResponse.ok(new CalendarDto(cal.getId(), cal.getName(), cal.getColor(), cal.getType(), true, cal.getInviteCode()));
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

        calendarMemberRepository.findByCalendarIdAndUserId(cal.getId(), user.getId())
                .orElseGet(() -> calendarMemberRepository.save(CalendarMember.builder()
                        .calendar(cal).user(user).role("EDITOR").build()));

        return ApiResponse.ok(new CalendarDto(cal.getId(), cal.getName(), cal.getColor(), cal.getType(), true, cal.getInviteCode()));
    }
}
