package com.dapnaecal.api.domain.auth.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Map;

@FeignClient(name = "kakaoApiClient", url = "https://kapi.kakao.com")
public interface KakaoOAuthFeignClient {

    @GetMapping("/v2/user/me")
    Map<String, Object> getUserProfile(@RequestHeader("Authorization") String bearerToken);
}
