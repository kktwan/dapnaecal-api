package com.dapnaecal.api.domain.auth.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Map;

@FeignClient(name = "googleApiClient", url = "https://www.googleapis.com")
public interface GoogleOAuthFeignClient {

    @GetMapping("/oauth2/v2/userinfo")
    Map<String, Object> getUserProfile(@RequestHeader("Authorization") String bearerToken);
}
