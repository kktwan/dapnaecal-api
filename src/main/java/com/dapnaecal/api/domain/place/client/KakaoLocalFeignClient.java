package com.dapnaecal.api.domain.place.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

@FeignClient(name = "kakao-local-client", url = "https://dapi.kakao.com")
public interface KakaoLocalFeignClient {

    @GetMapping("/v2/local/search/keyword.json")
    Map<String, Object> searchKeyword(
            @RequestHeader("Authorization") String authorization,
            @RequestParam("query") String query,
            @RequestParam("size") int size
    );
}
