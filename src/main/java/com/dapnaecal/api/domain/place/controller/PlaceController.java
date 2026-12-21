package com.dapnaecal.api.domain.place.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.domain.place.client.NominatimFeignClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Slf4j
@Tag(name = "Place", description = "지도 · 장소 검색 API (OpenFeign)")
@RestController
@RequestMapping("/api/v1/places")
@RequiredArgsConstructor
public class PlaceController {

    private final NominatimFeignClient nominatimFeignClient;

    public record PlaceResult(
            String name,
            String displayName,
            double lat,
            double lng
    ) {}

    @Operation(summary = "장소 검색", description = "키워드로 한국 내 장소와 위경도 좌표를 검색합니다.")
    @GetMapping("/search")
    public ApiResponse<List<PlaceResult>> search(@RequestParam("q") String q) {
        if (!StringUtils.hasText(q)) {
            return ApiResponse.ok(List.of());
        }
        try {
            List<Map<String, Object>> raw = nominatimFeignClient.search(
                    q.trim(), "json", 6, "kr", "ko", "DapnaecalApp/1.0"
            );
            List<PlaceResult> results = raw.stream()
                    .map(item -> {
                        String display = String.valueOf(item.getOrDefault("display_name", ""));
                        String name = String.valueOf(item.getOrDefault("name", display.split(",")[0]));
                        double lat = Double.parseDouble(String.valueOf(item.getOrDefault("lat", "37.5665")));
                        double lng = Double.parseDouble(String.valueOf(item.getOrDefault("lon", "126.9780")));
                        return new PlaceResult(name, display, lat, lng);
                    })
                    .toList();
            return ApiResponse.ok(results);
        } catch (Exception ex) {
            log.warn("Place search failed for '{}': {}", q, ex.getMessage());
            return ApiResponse.ok(List.of());
        }
    }
}
