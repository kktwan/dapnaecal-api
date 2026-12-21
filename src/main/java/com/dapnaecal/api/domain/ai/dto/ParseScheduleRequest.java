package com.dapnaecal.api.domain.ai.dto;

import jakarta.validation.constraints.NotBlank;

public record ParseScheduleRequest(
        @NotBlank(message = "일정 문장을 입력해 주세요.")
        String text,
        String timezone
) {}
