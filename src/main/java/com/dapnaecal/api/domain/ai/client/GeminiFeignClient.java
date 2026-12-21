package com.dapnaecal.api.domain.ai.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;
import java.util.Map;

@FeignClient(name = "geminiAiClient", url = "${dapnaecal.ai.gemini-base-url:https://generativelanguage.googleapis.com}")
public interface GeminiFeignClient {

    @PostMapping("/v1beta/models/{model}:generateContent")
    Map<String, Object> generateContent(
            @PathVariable("model") String model,
            @RequestHeader("x-goog-api-key") String apiKey,
            @RequestBody Map<String, Object> requestBody
    );

    static Map<String, Object> buildJsonPromptRequest(String prompt) {
        return Map.of(
                "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                "generationConfig", Map.of("responseMimeType", "application/json")
        );
    }
}
