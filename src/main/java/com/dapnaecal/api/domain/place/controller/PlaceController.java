package com.dapnaecal.api.domain.place.controller;

import com.dapnaecal.api.common.dto.ApiResponse;
import com.dapnaecal.api.domain.place.client.KakaoLocalFeignClient;
import com.dapnaecal.api.domain.place.client.NominatimFeignClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Slf4j
@Tag(name = "Place", description = "지도 · 장소 검색 API (카카오 로컬 우선 + OpenStreetMap 폴백)")
@RestController
@RequestMapping("/api/v1/places")
@RequiredArgsConstructor
public class PlaceController {

    private final KakaoLocalFeignClient kakaoLocalFeignClient;
    private final NominatimFeignClient nominatimFeignClient;

    @Value("${dapnaecal.oauth.kakao.client-id:}")
    private String kakaoRestApiKey;

    public record PlaceResult(
            String name,
            String displayName,
            double lat,
            double lng
    ) {}

    @Operation(summary = "장소 검색", description = "카카오 로컬 키워드 검색 우선, 실패 시 Nominatim으로 폴백합니다.")
    @GetMapping("/search")
    public ApiResponse<List<PlaceResult>> search(@RequestParam("q") String q) {
        if (!StringUtils.hasText(q)) {
            return ApiResponse.ok(List.of());
        }
        String keyword = q.trim();

        // 1. 카카오 로컬 키워드 검색 (국내 POI, 팝업/마켓/매장 검색 정확도 최상)
        if (StringUtils.hasText(kakaoRestApiKey)) {
            try {
                Map<String, Object> body = kakaoLocalFeignClient.searchKeyword(
                        "KakaoAK " + kakaoRestApiKey.trim(), keyword, 8
                );
                Object docsObj = body != null ? body.get("documents") : null;
                if (docsObj instanceof List<?> docs && !docs.isEmpty()) {
                    List<PlaceResult> kakaoResults = docs.stream()
                            .filter(Map.class::isInstance)
                            .map(Map.class::cast)
                            .map(doc -> {
                                String placeName = String.valueOf(doc.getOrDefault("place_name", keyword));
                                String roadAddr = String.valueOf(doc.getOrDefault("road_address_name", ""));
                                String addr = String.valueOf(doc.getOrDefault("address_name", ""));
                                String display = StringUtils.hasText(roadAddr) ? roadAddr : addr;
                                double lat = Double.parseDouble(String.valueOf(doc.getOrDefault("y", "37.5665")));
                                double lng = Double.parseDouble(String.valueOf(doc.getOrDefault("x", "126.9780")));
                                return new PlaceResult(placeName, StringUtils.hasText(display) ? display : placeName, lat, lng);
                            })
                            .toList();
                    if (!kakaoResults.isEmpty()) {
                        return ApiResponse.ok(kakaoResults);
                    }
                }
            } catch (Exception ex) {
                log.warn("Kakao local search failed for '{}', falling back to Nominatim: {}", keyword, ex.getMessage());
            }
        }

        // 2. OpenStreetMap Nominatim 폴백
        try {
            List<Map<String, Object>> raw = nominatimFeignClient.search(
                    keyword, "json", 6, "kr", "ko", "DapnaecalApp/1.0"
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
            log.warn("Place search failed for '{}': {}", keyword, ex.getMessage());
            return ApiResponse.ok(List.of());
        }
    }
}
