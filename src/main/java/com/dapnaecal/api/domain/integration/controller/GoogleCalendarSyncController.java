package com.dapnaecal.api.domain.integration.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.security.UserPrincipal;
import com.dapnaecal.api.domain.integration.service.GoogleCalendarSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "GoogleCalendarSync", description = "Google 캘린더 양방향 동기화 API")
@RestController
@RequestMapping("/api/v1/integrations/google")
@RequiredArgsConstructor
public class GoogleCalendarSyncController {

    private final GoogleCalendarSyncService syncService;

    public record CallbackRequest(@NotBlank String code) {}

    @Operation(summary = "구글 캘린더 연동 상태 조회")
    @GetMapping("/status")
    public ApiResponse<GoogleCalendarSyncService.SyncStatus> status(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(syncService.getStatus(principal.userId()));
    }

    @Operation(summary = "구글 캘린더 연동 인가 URL 조회")
    @GetMapping("/authorize-url")
    public ApiResponse<Map<String, String>> authorizeUrl() {
        return ApiResponse.ok(Map.of("url", syncService.getAuthorizeUrl()));
    }

    @Operation(summary = "구글 캘린더 연동 콜백 처리 및 초기 동기화")
    @PostMapping("/callback")
    public ApiResponse<GoogleCalendarSyncService.SyncResult> callback(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CallbackRequest req
    ) {
        return ApiResponse.ok(syncService.connectAndSync(principal.userId(), req.code()));
    }

    @Operation(summary = "구글 캘린더 수동 동기화 실행")
    @PostMapping("/sync")
    public ApiResponse<GoogleCalendarSyncService.SyncResult> sync(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.ok(syncService.syncFromGoogle(principal.userId()));
    }

    @Operation(summary = "구글 캘린더 연동 해제")
    @DeleteMapping("/disconnect")
    public ApiResponse<Void> disconnect(@AuthenticationPrincipal UserPrincipal principal) {
        syncService.disconnect(principal.userId());
        return ApiResponse.ok();
    }
}
