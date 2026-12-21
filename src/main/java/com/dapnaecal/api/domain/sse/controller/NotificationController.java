package com.dapnaecal.api.domain.sse.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.sse.repository.NotificationRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Notification", description = "사용자 알림함 조회 · 읽음 처리 · 비우기")
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationRepository notificationRepository;

    public record NotificationDto(
            Long id,
            String type,
            String message,
            boolean read,
            long timestamp
    ) {}

    @Operation(summary = "최근 알림 목록 조회 (최대 30건)")
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<NotificationDto>> list(@AuthenticationPrincipal UserPrincipal principal) {
        List<NotificationDto> items = notificationRepository
                .findTop30ByUserIdOrderByCreatedAtDesc(principal.userId())
                .stream()
                .map(n -> new NotificationDto(
                        n.getId(),
                        n.getType(),
                        n.getMessage(),
                        n.isRead(),
                        n.getCreatedAt().toInstant().toEpochMilli()
                ))
                .toList();
        return ApiResponse.ok(items);
    }

    @Operation(summary = "모든 알림 읽음 처리")
    @PatchMapping("/read-all")
    @Transactional
    public ApiResponse<Void> markAllRead(@AuthenticationPrincipal UserPrincipal principal) {
        notificationRepository.markAllReadByUserId(principal.userId());
        return ApiResponse.ok();
    }

    @Operation(summary = "알림함 비우기")
    @DeleteMapping
    @Transactional
    public ApiResponse<Void> clear(@AuthenticationPrincipal UserPrincipal principal) {
        notificationRepository.deleteAllByUserId(principal.userId());
        return ApiResponse.ok();
    }
}
