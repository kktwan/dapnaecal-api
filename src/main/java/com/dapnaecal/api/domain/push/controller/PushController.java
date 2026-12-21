package com.dapnaecal.api.domain.push.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.push.entity.PushSubscription;
import com.dapnaecal.api.domain.push.repository.PushSubscriptionRepository;
import com.dapnaecal.api.domain.push.service.WebPushService;
import com.dapnaecal.api.domain.user.entity.User;
import com.dapnaecal.api.domain.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "Push", description = "Web Push (PWA 안드로이드/iOS) 구독 및 발송 API")
@RestController
@RequestMapping("/api/v1/push")
@RequiredArgsConstructor
public class PushController {

    private final WebPushService webPushService;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final UserRepository userRepository;

    public record SubscribeRequest(
            @NotBlank String endpoint,
            @NotBlank String p256dh,
            @NotBlank String auth
    ) {}

    public record UnsubscribeRequest(@NotBlank String endpoint) {}

    @Operation(summary = "VAPID 공개키 조회")
    @GetMapping("/vapid-public-key")
    public ApiResponse<Map<String, Object>> getVapidPublicKey() {
        return ApiResponse.ok(Map.of(
                "enabled", webPushService.isEnabled(),
                "publicKey", webPushService.getVapidPublicKey()
        ));
    }

    @Operation(summary = "웹 푸시 구독 등록")
    @PostMapping("/subscribe")
    @Transactional
    public ApiResponse<Void> subscribe(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody SubscribeRequest req,
            HttpServletRequest httpReq
    ) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> BusinessException.notFound("사용자를 찾을 수 없습니다."));
        String ua = httpReq.getHeader("User-Agent");
        if (ua != null && ua.length() > 250) {
            ua = ua.substring(0, 250);
        }
        String finalUa = ua;
        pushSubscriptionRepository.findByEndpoint(req.endpoint())
                .ifPresentOrElse(
                        existing -> existing.updateKeys(user, req.p256dh(), req.auth(), finalUa),
                        () -> pushSubscriptionRepository.save(PushSubscription.builder()
                                .user(user)
                                .endpoint(req.endpoint())
                                .p256dh(req.p256dh())
                                .auth(req.auth())
                                .userAgent(finalUa)
                                .build())
                );
        return ApiResponse.ok();
    }

    @Operation(summary = "웹 푸시 구독 해제")
    @DeleteMapping("/subscribe")
    @Transactional
    public ApiResponse<Void> unsubscribe(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody UnsubscribeRequest req
    ) {
        pushSubscriptionRepository.deleteByEndpoint(req.endpoint());
        return ApiResponse.ok();
    }

    @Operation(summary = "테스트 푸시 알림 발송")
    @PostMapping("/test")
    public ApiResponse<Void> testPush(@AuthenticationPrincipal UserPrincipal principal) {
        webPushService.sendPushAsync(
                principal.userId(),
                "답내캘 푸시 테스트 ✨",
                "휴대폰/브라우저 푸시 알림이 정상적으로 연결되었습니다!",
                "/calendar"
        );
        return ApiResponse.ok();
    }
}
