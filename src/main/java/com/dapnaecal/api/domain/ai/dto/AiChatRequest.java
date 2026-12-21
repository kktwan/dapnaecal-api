package com.dapnaecal.api.domain.ai.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

public record AiChatRequest(
        @NotBlank(message = "메시지를 입력해 주세요.")
        String message,
        String timezone,
        List<ChatTurn> history,
        List<CalendarSummary> calendars,
        List<EventSummary> events,
        List<TodoSummary> todos
) {
    public record ChatTurn(String role, String text) {}

    public record CalendarSummary(
            String id,
            String name,
            String type
    ) {}

    public record EventSummary(
            String id,
            String title,
            String startAt,
            String endAt,
            boolean allDay,
            String location,
            String calendarName
    ) {}

    public record TodoSummary(
            String id,
            String title,
            String dueDate,
            boolean completed
    ) {}
}
