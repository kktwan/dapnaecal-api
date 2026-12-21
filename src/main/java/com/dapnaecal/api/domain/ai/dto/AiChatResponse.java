package com.dapnaecal.api.domain.ai.dto;

import java.util.List;

public record AiChatResponse(
        String reply,
        String actionType, // ANSWER, CREATE_EVENT, UPDATE_EVENT, DELETE_EVENT, CREATE_TODO, COMPLETE_TODO
        String targetId,
        String targetTitle,
        List<TargetRef> deleteTargets,
        String calendarId,
        String description,
        ParsedScheduleResponse parsedEvent,
        ParsedTodo parsedTodo,
        String provider
) {
    public record TargetRef(String id, String title) {}

    public record ParsedTodo(
            String title,
            String dueDate,
            String priority
    ) {}
}
