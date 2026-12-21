package com.dapnaecal.api.domain.sse.service;

import com.dapnaecal.api.domain.push.service.WebPushService;
import com.dapnaecal.api.domain.sse.entity.Notification;
import com.dapnaecal.api.domain.sse.repository.NotificationRepository;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Service
@RequiredArgsConstructor
public class SseNotificationService {

    private static final long DEFAULT_TIMEOUT_MS = 30 * 60 * 1000L; // 30 minutes
    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final WebPushService webPushService;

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
        pushToast(userId, type, message, "/calendar");
    }

    public void pushToast(Long userId, String type, String message, String targetUrl) {
        Long savedId = null;
        long timestamp = System.currentTimeMillis();
        try {
            if (userRepository.existsById(userId)) {
                Notification saved = notificationRepository.save(Notification.builder()
                        .user(userRepository.getReferenceById(userId))
                        .type(type != null ? type : "info")
                        .message(message)
                        .build());
                savedId = saved.getId();
                if (saved.getCreatedAt() != null) {
                    timestamp = saved.getCreatedAt().toInstant().toEpochMilli();
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to persist notification for user {}: {}", userId, ex.getMessage());
        }

        Map<String, Object> payload = new HashMap<>();
        if (savedId != null) {
            payload.put("id", savedId);
        }
        payload.put("type", type != null ? type : "info");
        payload.put("message", message);
        payload.put("timestamp", timestamp);
        sendEvent(userId, "notification", payload);

        // 등록된 모바일/브라우저 PWA 기기로 실제 웹 푸시 발송
        webPushService.sendPushAsync(userId, "답내캘", message, targetUrl != null ? targetUrl : "/calendar");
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
