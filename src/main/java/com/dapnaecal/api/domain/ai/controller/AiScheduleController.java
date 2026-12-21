package com.dapnaecal.api.domain.ai.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.ai.dto.AiChatRequest;
import com.dapnaecal.api.domain.ai.dto.AiChatResponse;
import com.dapnaecal.api.domain.ai.dto.ParseScheduleRequest;
import com.dapnaecal.api.domain.ai.dto.ParsedScheduleResponse;
import com.dapnaecal.api.domain.ai.entity.AiChatMessage;
import com.dapnaecal.api.domain.ai.repository.AiChatMessageRepository;
import com.dapnaecal.api.domain.ai.service.AiScheduleService;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;

@Slf4j
@Tag(name = "AI", description = "AI 자연어 일정 파싱 및 대화형 비서")
@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiScheduleController {

    private final AiScheduleService aiScheduleService;
    private final AiChatMessageRepository aiChatMessageRepository;
    private final UserRepository userRepository;

    public record AiChatMessageDto(
            Long id,
            String role,
            String content,
            String provider,
            long timestamp
    ) {}

    @Operation(summary = "자연어 일정 파싱", description = "한국어 문장을 구조화된 일정 초안으로 변환합니다.")
    @PostMapping("/parse-schedule")
    public ApiResponse<ParsedScheduleResponse> parseSchedule(@Valid @RequestBody ParseScheduleRequest request) {
        return ApiResponse.ok(aiScheduleService.parseSchedule(request));
    }

    @Operation(summary = "AI 캘린더 채팅", description = "일정 조회·브리핑·빈 시간 추천 및 대화형 일정/할 일 등록을 지원합니다.")
    @PostMapping("/chat")
    @Transactional
    public ApiResponse<AiChatResponse> chat(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AiChatRequest request
    ) {
        AiChatResponse response = aiScheduleService.chat(request);

        if (principal != null && userRepository.existsById(principal.userId())) {
            try {
                var userRef = userRepository.getReferenceById(principal.userId());
                aiChatMessageRepository.save(AiChatMessage.builder()
                        .user(userRef)
                        .role("user")
                        .content(request.message().trim())
                        .build());
                aiChatMessageRepository.save(AiChatMessage.builder()
                        .user(userRef)
                        .role("assistant")
                        .content(response.reply())
                        .provider(response.provider())
                        .build());
            } catch (Exception ex) {
                log.warn("Failed to persist AI chat messages for user {}: {}", principal.userId(), ex.getMessage());
            }
        }

        return ApiResponse.ok(response);
    }

    @Operation(summary = "AI 대화 내역 조회 (최근 50건)")
    @GetMapping("/chat/history")
    @Transactional(readOnly = true)
    public ApiResponse<List<AiChatMessageDto>> history(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            return ApiResponse.ok(List.of());
        }
        List<AiChatMessage> recent = new java.util.ArrayList<>(
                aiChatMessageRepository.findTop50ByUserIdOrderByCreatedAtDesc(principal.userId())
        );
        Collections.reverse(recent);
        List<AiChatMessageDto> dtos = recent.stream()
                .map(m -> new AiChatMessageDto(
                        m.getId(),
                        m.getRole(),
                        m.getContent(),
                        m.getProvider(),
                        m.getCreatedAt().toInstant().toEpochMilli()
                ))
                .toList();
        return ApiResponse.ok(dtos);
    }

    @Operation(summary = "AI 대화 내역 비우기")
    @DeleteMapping("/chat/history")
    @Transactional
    public ApiResponse<Void> clearHistory(@AuthenticationPrincipal UserPrincipal principal) {
        if (principal != null) {
            aiChatMessageRepository.deleteAllByUserId(principal.userId());
        }
        return ApiResponse.ok();
    }
}
