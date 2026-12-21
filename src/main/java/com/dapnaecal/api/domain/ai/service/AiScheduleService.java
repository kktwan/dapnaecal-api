package com.dapnaecal.api.domain.ai.service;

import com.dapnaecal.api.domain.ai.client.GeminiFeignClient;
import com.dapnaecal.api.domain.ai.dto.AiChatRequest;
import com.dapnaecal.api.domain.ai.dto.AiChatResponse;
import com.dapnaecal.api.domain.ai.dto.ParseScheduleRequest;
import com.dapnaecal.api.domain.ai.dto.ParsedScheduleResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiScheduleService {

    private final GeminiFeignClient geminiFeignClient;
    private final KoreanScheduleRuleParser ruleParser;
    private final ObjectMapper objectMapper;

    @Value("${dapnaecal.ai.gemini-api-key:}")
    private String geminiApiKey;

    @Value("${dapnaecal.ai.gemini-model:gemini-3.5-flash-lite}")
    private String geminiModel;

    public ParsedScheduleResponse parseSchedule(ParseScheduleRequest request) {
        ZoneId zoneId = StringUtils.hasText(request.timezone())
                ? ZoneId.of(request.timezone())
                : ZoneId.of("Asia/Seoul");

        if (!StringUtils.hasText(geminiApiKey)) {
            return ruleParser.parse(request.text(), zoneId);
        }

        try {
            String prompt = """
                    현재 시각은 %s (%s) 입니다.
                    사용자의 한국어 일정 문장을 아래 JSON 스키마로만 변환하세요:
                    {"title": string, "startAt": ISO8601 OffsetDateTime, "endAt": ISO8601 OffsetDateTime, "allDay": boolean, "location": string|null, "rrule": string|null, "reminderMinutes": number|null}
                    입력: %s
                    """.formatted(ZonedDateTime.now(zoneId), zoneId, request.text());

            Map<String, Object> response;
            try {
                response = geminiFeignClient.generateContent(
                        geminiModel,
                        geminiApiKey,
                        GeminiFeignClient.buildJsonPromptRequest(prompt)
                );
            } catch (Exception firstEx) {
                log.warn("Primary Gemini model '{}' failed ({}), retrying once...", geminiModel, firstEx.getMessage());
                Thread.sleep(500);
                response = geminiFeignClient.generateContent(
                        geminiModel,
                        geminiApiKey,
                        GeminiFeignClient.buildJsonPromptRequest(prompt)
                );
            }
            String jsonText = extractGeminiText(response);
            JsonNode node = objectMapper.readTree(jsonText);

            return new ParsedScheduleResponse(
                    node.path("title").asText(request.text()),
                    OffsetDateTime.parse(node.path("startAt").asText()),
                    OffsetDateTime.parse(node.path("endAt").asText()),
                    node.path("allDay").asBoolean(false),
                    node.path("location").isNull() ? null : node.path("location").asText(null),
                    node.path("rrule").isNull() ? null : node.path("rrule").asText(null),
                    node.path("reminderMinutes").isNumber() ? node.path("reminderMinutes").asInt() : 30,
                    "GEMINI"
            );
        } catch (Exception ex) {
            log.warn("Gemini AI parse failed, falling back to KoreanScheduleRuleParser: {}", ex.getMessage());
            return ruleParser.parse(request.text(), zoneId);
        }
    }

    public AiChatResponse chat(AiChatRequest request) {
        ZoneId zoneId = StringUtils.hasText(request.timezone())
                ? ZoneId.of(request.timezone())
                : ZoneId.of("Asia/Seoul");

        if (!StringUtils.hasText(geminiApiKey)) {
            return fallbackChat(request, zoneId);
        }

        try {
            ZonedDateTime now = ZonedDateTime.now(zoneId);
            StringBuilder dateRef = new StringBuilder();
            String[] koDays = {"", "월", "화", "수", "목", "금", "토", "일"};
            for (int i = 0; i < 14; i++) {
                ZonedDateTime d = now.plusDays(i);
                String tag = i == 0 ? "/오늘" : i == 1 ? "/내일" : i == 2 ? "/모레" : i == 3 ? "/글피" : "";
                if (i > 0) dateRef.append(", ");
                dateRef.append(d.toLocalDate())
                        .append("(")
                        .append(koDays[d.getDayOfWeek().getValue()])
                        .append(tag)
                        .append(")");
            }

            String historyJson = objectMapper.writeValueAsString(
                    request.history() != null ? request.history() : List.of()
            );
            String calendarsJson = objectMapper.writeValueAsString(
                    request.calendars() != null ? request.calendars() : List.of()
            );
            String eventsJson = objectMapper.writeValueAsString(
                    request.events() != null ? request.events() : List.of()
            );
            String todosJson = objectMapper.writeValueAsString(
                    request.todos() != null ? request.todos() : List.of()
            );

            String prompt = """
                    당신은 친근하고 유능한 한국어 AI 캘린더 비서 '답내캘 AI'입니다.
                    현재 시각: %s (%s, %s요일)
                    향후 14일 달력 기준표 (요일·날짜 계산 시 반드시 참고): %s
                    사용자의 캘린더 목록 (id, name, type): %s
                    최근 대화 내역: %s
                    사용자의 현재 일정 목록 (각 항목의 id를 정확히 참조하세요): %s
                    사용자의 현재 할 일 목록 (각 항목의 id를 정확히 참조하세요): %s

                    사용자 메시지를 분석해서 반드시 아래 JSON 형식으로만 응답하세요:
                    {
                      "reply": "사용자에게 보여줄 자연스럽고 간결한 한국어 답변 (2~3문장, 어떤 캘린더/날짜/시간/알림으로 잡았는지 자연스럽게 언급)",
                      "actionType": "CREATE_EVENT" | "UPDATE_EVENT" | "DELETE_EVENT" | "CREATE_TODO" | "COMPLETE_TODO" | "ANSWER",
                      "targetId": "단건 UPDATE_EVENT/COMPLETE_TODO 대상 id, 그 외 null",
                      "targetTitle": "대상 제목, 그 외 null",
                      "deleteTargets": null 또는 [{"id": "일정id", "title": "일정제목"}, ...],
                      "event": null 또는 {
                        "calendarId": "사용자의 캘린더 목록 중 가장 적합한 id (문자열)",
                        "title": string,
                        "description": string|null,
                        "startAt": "ISO8601 OffsetDateTime (예: 2026-12-22T15:00:00+09:00)",
                        "endAt": "ISO8601 OffsetDateTime",
                        "allDay": boolean,
                        "location": string|null,
                        "rrule": string|null,
                        "reminderMinutes": number|null
                      },
                      "todo": null 또는 {
                        "title": string,
                        "dueDate": "YYYY-MM-DD 또는 null",
                        "priority": "LOW" | "MEDIUM" | "HIGH"
                      }
                    }

                    규칙:
                    1. 캘린더 선택: 사용자가 캘린더 이름이나 성격("커플", "공유", "업무", "회사", "운동", "개인" 등)을 말하면 사용자의 캘린더 목록에서 가장 일치하는 id를 event.calendarId에 정확히 넣으세요. 별도 언급이 없으면 첫 번째 PERSONAL 캘린더 id를 선택하세요.
                    2. 날짜·기간 계산: "오늘/내일/모레/글피/이번주 X요일/다음주 X요일/주말/12월 25일/크리스마스/24일부터 26일까지(2박3일)" 등은 반드시 위 14일 달력 기준표로 정확히 계산하세요.
                    3. 시간 계산: "아침(09:00)/점심(12:00)/저녁(19:00)/밤(21:00)/반(30분)/2시간 동안/3시부터 5시 반까지" 등을 정확히 반영하고, 종료 시간이 없으면 기본 +1시간으로 설정하세요.
                    4. 종일 일정: "종일/하루종일/연차/휴가/생일/기념일" 등 특정 시간이 없는 일정은 allDay=true (startAt 00:00:00+09:00, endAt 23:59:00+09:00)로 설정하세요.
                    5. 반복 일정: "매일"->"FREQ=DAILY", "매주 월수금"->"FREQ=WEEKLY;BYDAY=MO,WE,FR", "매주 화요일"->"FREQ=WEEKLY;BYDAY=TU", "매달 1일"->"FREQ=MONTHLY;BYMONTHDAY=1", "매년"->"FREQ=YEARLY" 형태로 rrule을 채우세요.
                    6. 메모/내용: 준비물, 링크, 세부 메모 요청이 있으면 event.description에 넣으세요.
                    7. 알림 시간: "정시/시작 시"=0, "5분 전"=5, "10분 전"=10, "30분 전"=30, "1시간 전"=60, "하루 전"=1440, "알림 없이/알림 끄기"=null, 별도 언급이 없으면 기본 0(일정 시작 시)으로 설정하세요.
                    8. 대화 맥락: 최근 대화 내역("그거 옮겨줘", "전부 삭제해줘", "공유 캘린더로 바꿔줘" 등)을 반드시 반영하세요.
                    9. 일정 삭제: 단건/다건("오늘 일정 전부 삭제" 포함) 모두 거부하지 말고 deleteTargets 배열에 담아 actionType="DELETE_EVENT"로 응답하세요.
                    10. 새 일정->CREATE_EVENT, 기존 일정 수정->UPDATE_EVENT(targetId+event), 새 할 일->CREATE_TODO, 할 일 완료->COMPLETE_TODO, 질문/브리핑/빈 시간 조회->ANSWER.

                    사용자 메시지: %s
                    """.formatted(
                    now, zoneId, koDays[now.getDayOfWeek().getValue()],
                    dateRef, calendarsJson, historyJson, eventsJson, todosJson, request.message()
            );

            Map<String, Object> response;
            try {
                response = geminiFeignClient.generateContent(
                        geminiModel,
                        geminiApiKey,
                        GeminiFeignClient.buildJsonPromptRequest(prompt)
                );
            } catch (Exception firstEx) {
                log.warn("Primary Gemini model '{}' failed ({}), retrying once...", geminiModel, firstEx.getMessage());
                Thread.sleep(500);
                response = geminiFeignClient.generateContent(
                        geminiModel,
                        geminiApiKey,
                        GeminiFeignClient.buildJsonPromptRequest(prompt)
                );
            }
            String jsonText = extractGeminiText(response);
            JsonNode node = objectMapper.readTree(jsonText);

            String reply = node.path("reply").asText("요청을 처리했습니다.");
            String actionType = node.path("actionType").asText("ANSWER");
            String targetId = node.path("targetId").isNull() ? null : node.path("targetId").asText(null);
            String targetTitle = node.path("targetTitle").isNull() ? null : node.path("targetTitle").asText(null);

            List<AiChatResponse.TargetRef> deleteTargets = new ArrayList<>();
            if ("DELETE_EVENT".equals(actionType)) {
                if (node.has("deleteTargets") && node.get("deleteTargets").isArray()) {
                    for (JsonNode item : node.get("deleteTargets")) {
                        String id = item.path("id").asText("");
                        String title = item.path("title").asText("일정");
                        if (!id.isBlank()) {
                            deleteTargets.add(new AiChatResponse.TargetRef(id, title));
                        }
                    }
                } else if (StringUtils.hasText(targetId)) {
                    deleteTargets.add(new AiChatResponse.TargetRef(targetId, targetTitle != null ? targetTitle : "일정"));
                }
            }

            ParsedScheduleResponse parsedEvent = null;
            String eventCalendarId = null;
            String eventDescription = null;
            if (("CREATE_EVENT".equals(actionType) || "UPDATE_EVENT".equals(actionType))
                    && node.has("event") && !node.get("event").isNull()) {
                JsonNode ev = node.get("event");
                eventCalendarId = ev.has("calendarId") && !ev.get("calendarId").isNull()
                        ? ev.path("calendarId").asText(null) : null;
                eventDescription = ev.has("description") && !ev.get("description").isNull()
                        ? ev.path("description").asText(null) : null;
                Integer reminderMinutes = ev.has("reminderMinutes")
                        ? (ev.get("reminderMinutes").isNull() ? null : ev.get("reminderMinutes").asInt(0))
                        : 0;
                parsedEvent = new ParsedScheduleResponse(
                        ev.path("title").asText(targetTitle != null ? targetTitle : request.message()),
                        OffsetDateTime.parse(ev.path("startAt").asText()),
                        OffsetDateTime.parse(ev.path("endAt").asText()),
                        ev.path("allDay").asBoolean(false),
                        ev.path("location").isNull() ? null : ev.path("location").asText(null),
                        ev.path("rrule").isNull() ? null : ev.path("rrule").asText(null),
                        reminderMinutes,
                        "GEMINI"
                );
            }

            AiChatResponse.ParsedTodo parsedTodo = null;
            if ("CREATE_TODO".equals(actionType) && node.has("todo") && !node.get("todo").isNull()) {
                JsonNode td = node.get("todo");
                parsedTodo = new AiChatResponse.ParsedTodo(
                        td.path("title").asText(request.message()),
                        td.path("dueDate").isNull() ? null : td.path("dueDate").asText(null),
                        td.path("priority").asText("MEDIUM")
                );
            }

            return new AiChatResponse(
                    reply,
                    actionType,
                    targetId,
                    targetTitle,
                    deleteTargets.isEmpty() ? null : deleteTargets,
                    eventCalendarId,
                    eventDescription,
                    parsedEvent,
                    parsedTodo,
                    "GEMINI"
            );
        } catch (Exception ex) {
            log.warn("Gemini AI chat failed, falling back: {}", ex.getMessage());
            return fallbackChat(request, zoneId);
        }
    }

    private AiChatResponse fallbackChat(AiChatRequest request, ZoneId zoneId) {
        String msg = request.message();
        if (msg.contains("할 일") || msg.contains("투두")) {
            String title = msg.replaceAll("(할 일에?|투두에?|추가해줘|등록해줘)", "").trim();
            return new AiChatResponse(
                    "'" + title + "' 항목을 할 일로 정리했어요. 아래 버튼으로 바로 추가할 수 있어요!",
                    "CREATE_TODO",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    new AiChatResponse.ParsedTodo(title.isEmpty() ? msg : title, null, "MEDIUM"),
                    "RULE_FALLBACK"
            );
        }
        ParsedScheduleResponse parsed = ruleParser.parse(msg, zoneId);
        return new AiChatResponse(
                "요청하신 일정을 정리해 봤어요. 확인 후 바로 캘린더에 등록해 보세요!",
                "CREATE_EVENT",
                null,
                null,
                null,
                null,
                null,
                parsed,
                null,
                "RULE_FALLBACK"
        );
    }

    @SuppressWarnings("unchecked")
    private String extractGeminiText(Map<String, Object> response) {
        var candidates = (List<Map<String, Object>>) response.get("candidates");
        var content = (Map<String, Object>) candidates.getFirst().get("content");
        var parts = (List<Map<String, Object>>) content.get("parts");
        return String.valueOf(parts.getFirst().get("text"));
    }
}
