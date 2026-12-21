package com.dapnaecal.api.domain.push.service;

import com.dapnaecal.api.domain.push.entity.PushSubscription;
import com.dapnaecal.api.domain.push.repository.PushSubscriptionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.security.Security;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebPushService {

    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final ObjectMapper objectMapper;

    @Value("${dapnaecal.push.vapid-public-key:}")
    private String vapidPublicKey;

    @Value("${dapnaecal.push.vapid-private-key:}")
    private String vapidPrivateKey;

    @Value("${dapnaecal.push.vapid-subject:mailto:admin@dapnaecal.duckdns.org}")
    private String vapidSubject;

    private PushService pushService;

    @PostConstruct
    void init() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        if (StringUtils.hasText(vapidPublicKey) && StringUtils.hasText(vapidPrivateKey)) {
            try {
                this.pushService = new PushService(vapidPublicKey.trim(), vapidPrivateKey.trim(), vapidSubject.trim());
                log.info("WebPushService initialized with VAPID keys.");
            } catch (Exception ex) {
                log.warn("Failed to initialize WebPushService: {}", ex.getMessage());
            }
        } else {
            log.info("WebPushService disabled (VAPID keys not configured).");
        }
    }

    public String getVapidPublicKey() {
        return vapidPublicKey != null ? vapidPublicKey.trim() : "";
    }

    public boolean isEnabled() {
        return pushService != null;
    }

    public void sendPushAsync(Long userId, String title, String body, String url) {
        if (pushService == null) return;
        List<PushSubscription> subs = pushSubscriptionRepository.findAllByUserId(userId);
        if (subs.isEmpty()) return;

        CompletableFuture.runAsync(() -> {
            try {
                String payload = objectMapper.writeValueAsString(Map.of(
                        "title", title,
                        "body", body,
                        "url", url != null ? url : "/calendar"
                ));
                for (PushSubscription sub : subs) {
                    try {
                        Notification notification = new Notification(
                                sub.getEndpoint(),
                                sub.getP256dh(),
                                sub.getAuth(),
                                payload
                        );
                        HttpResponse resp = pushService.send(notification);
                        int status = resp != null ? resp.getStatusLine().getStatusCode() : 0;
                        if (status == 404 || status == 410) {
                            log.info("Removing expired push subscription {} (status={})", sub.getId(), status);
                            pushSubscriptionRepository.deleteById(sub.getId());
                        } else if (status >= 400) {
                            log.warn("WebPush failed for sub {} with HTTP {}", sub.getId(), status);
                        }
                    } catch (Exception ex) {
                        log.warn("WebPush send error for sub {}: {}", sub.getId(), ex.getMessage());
                    }
                }
            } catch (Exception ex) {
                log.warn("WebPush serialization error: {}", ex.getMessage());
            }
        });
    }
}
