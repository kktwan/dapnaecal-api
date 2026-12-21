package com.dapnaecal.api.domain.ai.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.domain.ai.dto.AiChatRequest;
import com.dapnaecal.api.domain.ai.dto.AiChatResponse;
import com.dapnaecal.api.domain.ai.dto.ParseScheduleRequest;
import com.dapnaecal.api.domain.ai.dto.ParsedScheduleResponse;
import com.dapnaecal.api.domain.ai.service.AiScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI", description = "AI 자연어 일정 파싱 및 대화형 비서")
@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiScheduleController {

    private final AiScheduleService aiScheduleService;

    @Operation(summary = "자연어 일정 파싱", description = "한국어 문장을 구조화된 일정 초안으로 변환합니다.")
    @PostMapping("/parse-schedule")
    public ApiResponse<ParsedScheduleResponse> parseSchedule(@Valid @RequestBody ParseScheduleRequest request) {
        return ApiResponse.ok(aiScheduleService.parseSchedule(request));
    }

    @Operation(summary = "AI 캘린더 채팅", description = "일정 조회·브리핑·빈 시간 추천 및 대화형 일정/할 일 등록을 지원합니다.")
    @PostMapping("/chat")
    public ApiResponse<AiChatResponse> chat(@Valid @RequestBody AiChatRequest request) {
        return ApiResponse.ok(aiScheduleService.chat(request));
    }
}
