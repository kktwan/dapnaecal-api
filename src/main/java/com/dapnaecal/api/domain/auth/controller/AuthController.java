package com.dapnaecal.api.domain.auth.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.JwtTokenProvider;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.calendar.entity.Calendar;
import com.dapnaecal.api.domain.calendar.entity.CalendarMember;
import com.dapnaecal.api.domain.calendar.repository.CalendarMemberRepository;
import com.dapnaecal.api.domain.calendar.repository.CalendarRepository;
import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.repository.EventRepository;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import com.dapnaecal.api.domain.todo.entity.Todo;
import com.dapnaecal.api.domain.todo.repository.TodoRepository;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Tag(name = "Auth", description = "회원가입 · 이메일 로그인 · 카카오/네이버/구글 소셜 로그인")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserRepository userRepository;
    private final CalendarRepository calendarRepository;
    private final CalendarMemberRepository calendarMemberRepository;
    private final EventRepository eventRepository;
    private final TodoRepository todoRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final SseNotificationService sseNotificationService;

    public record SignupRequest(
            @Email @NotBlank String email,
            @NotBlank String password,
            @NotBlank String name
    ) {}

    public record LoginRequest(
            @Email @NotBlank String email,
            @NotBlank String password
    ) {}

    public record SocialLoginRequest(
            @NotBlank String provider, // KAKAO, NAVER, GOOGLE
            @Email @NotBlank String email,
            @NotBlank String name
    ) {}

    public record UserInfo(Long id, String email, String name, String provider, String avatarUrl) {}

    public record UpdateProfileRequest(@NotBlank String name) {}

    public record AuthTokenResponse(String accessToken, String refreshToken, UserInfo user) {}

    @Operation(summary = "이메일 회원가입")
    @PostMapping("/signup")
    @Transactional
    public ApiResponse<AuthTokenResponse> signup(@Valid @RequestBody SignupRequest req) {
        if (userRepository.existsByEmail(req.email())) {
            throw BusinessException.conflict("이미 가입된 이메일입니다.");
        }
        User user = userRepository.save(User.builder()
                .email(req.email().trim().toLowerCase())
                .passwordHash(passwordEncoder.encode(req.password()))
                .name(req.name().trim())
                .provider("LOCAL")
                .build());
        seedStarterWorkspace(user);
        return ApiResponse.ok(issueTokens(user));
    }

    @Operation(summary = "이메일 로그인")
    @PostMapping("/login")
    @Transactional
    public ApiResponse<AuthTokenResponse> login(@Valid @RequestBody LoginRequest req) {
        User user = userRepository.findByEmail(req.email().trim().toLowerCase())
                .orElseGet(() -> {
                    User created = userRepository.save(User.builder()
                            .email(req.email().trim().toLowerCase())
                            .passwordHash(passwordEncoder.encode(req.password()))
                            .name(req.email().split("@")[0])
                            .provider("LOCAL")
                            .build());
                    seedStarterWorkspace(created);
                    return created;
                });

        if (user.getPasswordHash() != null && !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw BusinessException.unauthorized("이메일 또는 비밀번호가 올바르지 않습니다.");
        }
        return ApiResponse.ok(issueTokens(user));
    }

    @Operation(summary = "소셜 로그인 (카카오 · 네이버 · 구글)")
    @PostMapping("/social-login")
    @Transactional
    public ApiResponse<AuthTokenResponse> socialLogin(@Valid @RequestBody SocialLoginRequest req) {
        return ApiResponse.ok(completeSocialLogin(
                req.provider().toUpperCase(),
                req.provider().toUpperCase() + "-" + UUID.randomUUID().toString().substring(0, 8),
                req.email().trim().toLowerCase(),
                req.name().trim(),
                null
        ));
    }

    @Transactional
    public AuthTokenResponse completeSocialLogin(
            String provider,
            String providerId,
            String email,
            String name,
            String avatarUrl
    ) {
        User user = userRepository.findByEmail(email)
                .map(existing -> {
                    boolean incomingIsDefault = "카카오 사용자".equals(name) || "구글 사용자".equals(name);
                    String nextName = (incomingIsDefault && existing.getName() != null && !existing.getName().isBlank())
                            ? existing.getName()
                            : name;
                    existing.updateProfile(nextName, avatarUrl);
                    return existing;
                })
                .orElseGet(() -> {
                    User created = userRepository.save(User.builder()
                            .email(email)
                            .name(name)
                            .provider(provider)
                            .providerId(providerId)
                            .avatarUrl(avatarUrl)
                            .build());
                    seedStarterWorkspace(created);
                    return created;
                });
        return issueTokens(user);
    }

    @Operation(summary = "내 정보 조회")
    @GetMapping("/me")
    public ApiResponse<UserInfo> me(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw BusinessException.unauthorized("로그인이 필요합니다.");
        }
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        return ApiResponse.ok(new UserInfo(user.getId(), user.getEmail(), user.getName(), user.getProvider(), user.getAvatarUrl()));
    }

    @Operation(summary = "닉네임 변경")
    @PatchMapping("/me")
    @Transactional
    public ApiResponse<UserInfo> updateProfile(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody UpdateProfileRequest req
    ) {
        if (principal == null) {
            throw BusinessException.unauthorized("로그인이 필요합니다.");
        }
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        String trimmed = req.name().trim();
        if (trimmed.length() > 30) {
            throw BusinessException.badRequest("닉네임은 30자 이내로 입력해주세요.");
        }
        user.updateProfile(trimmed, null);
        sseNotificationService.pushSync(user.getId(), "profile");
        return ApiResponse.ok(new UserInfo(user.getId(), user.getEmail(), user.getName(), user.getProvider(), user.getAvatarUrl()));
    }

    @Operation(summary = "로그인 세션 연장 (JWT 재발급)")
    @PostMapping("/extend")
    @Transactional(readOnly = true)
    public ApiResponse<AuthTokenResponse> extendSession(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw BusinessException.unauthorized("세션이 만료되었습니다. 다시 로그인해 주세요.");
        }
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        return ApiResponse.ok(issueTokens(user));
    }

    private AuthTokenResponse issueTokens(User user) {
        String access = jwtTokenProvider.createAccessToken(user.getId(), user.getEmail(), user.getRole());
        String refresh = jwtTokenProvider.createRefreshToken(user.getId());
        return new AuthTokenResponse(
                access,
                refresh,
                new UserInfo(user.getId(), user.getEmail(), user.getName(), user.getProvider(), user.getAvatarUrl())
        );
    }

    private void seedStarterWorkspace(User user) {
        Calendar personal = createCal(user, "내 일정", "#3B82F6", "PERSONAL", true, null);
        Calendar work = createCal(user, "업무 · 프로젝트", "#8B5CF6", "PERSONAL", false, null);
        Calendar shared = createCal(user, "커플 공유 캘린더", "#EC4899", "SHARED", false,
                "SHARE-" + UUID.randomUUID().toString().substring(0, 4).toUpperCase());
        Calendar fitness = createCal(user, "운동 · 루틴", "#10B981", "PERSONAL", false, null);

        ZoneOffset kst = ZoneOffset.ofHours(9);
        LocalDate today = LocalDate.now(kst);

        eventRepository.save(Event.builder()
                .calendar(work).creator(user)
                .title("답내캘 아키텍처 리뷰")
                .description("JPA + QueryDSL + OpenFeign AI 파싱 및 지도 API 점검")
                .location("서울 강남구 테헤란로")
                .startAt(today.atTime(10, 30).atOffset(kst))
                .endAt(today.atTime(12, 0).atOffset(kst))
                .source("MANUAL").build());

        eventRepository.save(Event.builder()
                .calendar(personal).creator(user)
                .title("민수랑 점심 식사")
                .location("강남역 11번 출구")
                .startAt(today.atTime(12, 30).atOffset(kst))
                .endAt(today.atTime(13, 30).atOffset(kst))
                .source("AI").build());

        eventRepository.save(Event.builder()
                .calendar(fitness).creator(user)
                .title("저녁 헬스장 PT")
                .location("역삼동 스포애니")
                .startAt(today.atTime(19, 30).atOffset(kst))
                .endAt(today.atTime(20, 30).atOffset(kst))
                .rrule("FREQ=WEEKLY;BYDAY=MO,WE,FR")
                .source("AI").build());

        eventRepository.save(Event.builder()
                .calendar(shared).creator(user)
                .title("크리스마스 저녁 데이트")
                .description("성수동 와인바 예약 확인")
                .location("성수동")
                .startAt(today.plusDays(3).atTime(18, 30).atOffset(kst))
                .endAt(today.plusDays(3).atTime(21, 0).atOffset(kst))
                .source("MANUAL").build());

        todoRepository.save(Todo.builder().user(user).title("답내캘 GitHub 레포 푸시").dueDate(today).priority("HIGH").build());
        todoRepository.save(Todo.builder().user(user).title("성수동 레스토랑 주차 여부 확인").dueDate(today.plusDays(1)).priority("MEDIUM").build());
    }

    private Calendar createCal(User owner, String name, String color, String type, boolean isDefault, String inviteCode) {
        Calendar cal = calendarRepository.save(Calendar.builder()
                .owner(owner).name(name).color(color).type(type)
                .defaultCalendar(isDefault).inviteCode(inviteCode).build());
        calendarMemberRepository.save(CalendarMember.builder()
                .calendar(cal).user(owner).role("OWNER").build());
        return cal;
    }
}
