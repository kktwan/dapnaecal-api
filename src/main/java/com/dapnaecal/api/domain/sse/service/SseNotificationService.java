package com.dapnaecal.api.domain.sse.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
public class SseNotificationService {

    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L; // 30 minutes
    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(Long userId) {
        SseEmitter emitter = new SseEmitter(DEFAULT_TIMEOUT_MS);
        emitters.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>()).add(emitter);

        Runnable cleanup = () -> removeEmitter(userId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        sendToEmitter(userId, emitter, "connected", Map.of(
                "type", "info",
                "message", "실시간 캘린더 알림(SSE)이 연결되었습니다."
        ));
        return emitter;
    }

    public void pushToast(Long userId, String type, String message) {
        sendEvent(userId, "notification", Map.of(
                "type", type,
                "message", message,
                "timestamp", System.currentTimeMillis()
        ));
    }

    public void pushSync(Long userId, String resource) {
        sendEvent(userId, "sync", Map.of(
                "resource", resource,
                "timestamp", System.currentTimeMillis()
        ));
    }

    private void sendEvent(Long userId, String eventName, Object payload) {
        List<SseEmitter> list = emitters.get(userId);
        if (list == null || list.isEmpty()) return;
        for (SseEmitter emitter : list) {
            sendToEmitter(userId, emitter, eventName, payload);
        }
    }

    private void sendToEmitter(Long userId, SseEmitter emitter, String eventName, Object payload) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload));
        } catch (IOException ex) {
            removeEmitter(userId, emitter);
        }
    }

    private void removeEmitter(Long userId, SseEmitter emitter) {
        List<SseEmitter> list = emitters.get(userId);
        if (list != null) {
            list.remove(emitter);
            if (list.isEmpty()) {
                emitters.remove(userId);
            }
        }
    }
}
