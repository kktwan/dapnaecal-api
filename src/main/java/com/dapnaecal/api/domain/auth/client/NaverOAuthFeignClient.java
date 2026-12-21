package com.dapnaecal.api.domain.auth.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Map;

@FeignClient(name = "naverApiClient", url = "https://openapi.naver.com")
public interface NaverOAuthFeignClient {

    @GetMapping("/v1/nid/me")
    Map<String, Object> getUserProfile(@RequestHeader("Authorization") String bearerToken);
}
