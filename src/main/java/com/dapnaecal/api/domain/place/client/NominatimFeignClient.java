package com.dapnaecal.api.domain.place.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

@FeignClient(name = "nominatimMapClient", url = "https://nominatim.openstreetmap.org")
public interface NominatimFeignClient {

    @GetMapping("/search")
    List<Map<String, Object>> search(
            @RequestParam("q") String query,
            @RequestParam("format") String format,
            @RequestParam("limit") int limit,
            @RequestParam("countrycodes") String countryCodes,
            @RequestParam("accept-language") String acceptLanguage,
            @RequestHeader("User-Agent") String userAgent
    );
}
