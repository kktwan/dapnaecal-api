package com.dapnaecal.api.domain.auth.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.common.exception.BusinessException;
import com.dapnaecal.api.domain.auth.client.GoogleOAuthFeignClient;
import com.dapnaecal.api.domain.auth.client.GoogleTokenFeignClient;
import com.dapnaecal.api.domain.auth.client.KakaoOAuthFeignClient;
import com.dapnaecal.api.domain.auth.client.KakaoTokenFeignClient;
import com.dapnaecal.api.domain.auth.config.OAuthProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

@Slf4j
@Tag(name = "OAuth2", description = "카카오 · 구글 정식 OAuth2 인가 및 콜백 처리 (OpenFeign)")
@RestController
@RequestMapping("/api/v1/auth/oauth2")
@RequiredArgsConstructor
public class OAuth2Controller {

    private final OAuthProperties oauthProperties;
    private final KakaoTokenFeignClient kakaoTokenClient;
    private final KakaoOAuthFeignClient kakaoUserClient;
    private final GoogleTokenFeignClient googleTokenClient;
    private final GoogleOAuthFeignClient googleUserClient;
    private final AuthController authController;

    public record AuthorizeUrlResponse(String url) {}
    public record OAuthCallbackRequest(@NotBlank String code) {}

    @Operation(summary = "소셜 로그인 인가 URL 조회")
    @GetMapping("/{provider}/authorize-url")
    public ApiResponse<AuthorizeUrlResponse> getAuthorizeUrl(@PathVariable String provider) {
        String p = provider.toLowerCase();
        if ("kakao".equals(p)) {
            var cfg = oauthProperties.kakao();
            if (!StringUtils.hasText(cfg.clientId())) {
                throw BusinessException.badRequest("KAKAO_CLIENT_ID가 설정되지 않았습니다.");
            }
            String url = UriComponentsBuilder.fromUriString("https://kauth.kakao.com/oauth/authorize")
                    .queryParam("client_id", cfg.clientId())
                    .queryParam("redirect_uri", cfg.redirectUri())
                    .queryParam("response_type", "code")
                    .build(true)
                    .toUriString();
            return ApiResponse.ok(new AuthorizeUrlResponse(url));
        }
        if ("google".equals(p)) {
            var cfg = oauthProperties.google();
            if (!StringUtils.hasText(cfg.clientId())) {
                throw BusinessException.badRequest("GOOGLE_CLIENT_ID가 설정되지 않았습니다.");
            }
            String url = UriComponentsBuilder.fromUriString("https://accounts.google.com/o/oauth2/v2/auth")
                    .queryParam("client_id", cfg.clientId())
                    .queryParam("redirect_uri", cfg.redirectUri())
                    .queryParam("response_type", "code")
                    .queryParam("scope", "openid email profile")
                    .queryParam("access_type", "offline")
                    .queryParam("prompt", "select_account")
                    .build()
                    .encode()
                    .toUriString();
            return ApiResponse.ok(new AuthorizeUrlResponse(url));
        }
        throw BusinessException.badRequest("지원하지 않는 OAuth 프로바이더입니다: " + provider);
    }

    @Operation(summary = "소셜 로그인 인가 코드 콜백 처리 (OpenFeign 토큰·프로필 교환)")
    @PostMapping("/{provider}/callback")
    @SuppressWarnings("unchecked")
    public ApiResponse<AuthController.AuthTokenResponse> handleCallback(
            @PathVariable String provider,
            @Valid @RequestBody OAuthCallbackRequest req
    ) {
        String p = provider.toLowerCase();
        try {
            if ("kakao".equals(p)) {
                var cfg = oauthProperties.kakao();
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("grant_type", "authorization_code");
                form.add("client_id", cfg.clientId());
                form.add("redirect_uri", cfg.redirectUri());
                form.add("code", req.code());
                if (StringUtils.hasText(cfg.clientSecret()) && cfg.clientSecret().matches("^[\\x20-\\x7E]+$")) {
                    form.add("client_secret", cfg.clientSecret());
                }
                Map<String, Object> tokenRes = kakaoTokenClient.exchangeToken(form);
                String accessToken = String.valueOf(tokenRes.get("access_token"));
                Map<String, Object> profile = kakaoUserClient.getUserProfile("Bearer " + accessToken);

                String providerId = String.valueOf(profile.get("id"));
                Map<String, Object> kakaoAccount = (Map<String, Object>) profile.getOrDefault("kakao_account", Map.of());
                Map<String, Object> profileObj = (Map<String, Object>) kakaoAccount.getOrDefault("profile", Map.of());

                String nickname = String.valueOf(profileObj.getOrDefault("nickname", "카카오 사용자"));
                String email = kakaoAccount.get("email") != null
                        ? String.valueOf(kakaoAccount.get("email"))
                        : "kakao_" + providerId + "@kakao.local";
                String avatar = profileObj.get("profile_image_url") != null
                        ? String.valueOf(profileObj.get("profile_image_url"))
                        : null;

                return ApiResponse.ok(authController.completeSocialLogin("KAKAO", providerId, email, nickname, avatar));
            }

            if ("google".equals(p)) {
                var cfg = oauthProperties.google();
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("grant_type", "authorization_code");
                form.add("client_id", cfg.clientId());
                form.add("client_secret", cfg.clientSecret());
                form.add("redirect_uri", cfg.redirectUri());
                form.add("code", req.code());
                Map<String, Object> tokenRes = googleTokenClient.exchangeToken(form);
                String accessToken = String.valueOf(tokenRes.get("access_token"));
                Map<String, Object> profile = googleUserClient.getUserProfile("Bearer " + accessToken);

                String providerId = String.valueOf(profile.get("id"));
                String email = String.valueOf(profile.get("email"));
                String name = String.valueOf(profile.getOrDefault("name", email.split("@")[0]));
                String avatar = profile.get("picture") != null ? String.valueOf(profile.get("picture")) : null;

                return ApiResponse.ok(authController.completeSocialLogin("GOOGLE", providerId, email, name, avatar));
            }
        } catch (Exception ex) {
            log.error("OAuth2 callback failed for {}: {}", provider, ex.getMessage());
            throw BusinessException.unauthorized(provider.toUpperCase() + " 로그인 인증에 실패했습니다. 설정을 확인해 주세요.");
        }
        throw BusinessException.badRequest("지원하지 않는 OAuth 프로바이더입니다: " + provider);
    }
}
