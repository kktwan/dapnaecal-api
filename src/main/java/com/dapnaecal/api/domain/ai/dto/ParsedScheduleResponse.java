package com.dapnaecal.api.domain.ai.dto;

import java.time.OffsetDateTime;

public record ParsedScheduleResponse(
        String title,
        OffsetDateTime startAt,
        OffsetDateTime endAt,
        boolean allDay,
        String location,
        String rrule,
        Integer reminderMinutes,
        String provider
) {}
