package com.dapnaecal.api.domain.sse.controller;

import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.JwtTokenProvider;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.sse.service.SseNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "SSE", description = "실시간 알림 · 일정/할 일 동기화 SSE 스트림")
@RestController
@RequestMapping("/api/v1/sse")
@RequiredArgsConstructor
public class SseController {

    private final SseNotificationService sseNotificationService;
    private final JwtTokenProvider jwtTokenProvider;

    @Operation(summary = "SSE 실시간 스트림 구독")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(value = "token", required = false) String token
    ) {
        Long userId = null;
        if (principal != null) {
            userId = principal.userId();
        } else if (StringUtils.hasText(token)) {
            userId = jwtTokenProvider.parseAccessToken(token).userId();
        }
        if (userId == null) {
            throw BusinessException.unauthorized("SSE 구독을 위해 로그인이 필요합니다.");
        }
        return sseNotificationService.subscribe(userId);
    }
}
