package com.dapnaecal.api.domain.integration.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@FeignClient(name = "googleCalendarClient", url = "https://www.googleapis.com/calendar/v3")
public interface GoogleCalendarFeignClient {

    @GetMapping("/calendars/primary/events")
    Map<String, Object> listPrimaryEvents(
            @RequestHeader("Authorization") String authorization,
            @RequestParam("timeMin") String timeMin,
            @RequestParam("timeMax") String timeMax,
            @RequestParam("singleEvents") boolean singleEvents,
            @RequestParam("maxResults") int maxResults
    );

    @PostMapping("/calendars/primary/events")
    Map<String, Object> createPrimaryEvent(
            @RequestHeader("Authorization") String authorization,
            @RequestBody Map<String, Object> body
    );

    @PutMapping("/calendars/primary/events/{eventId}")
    Map<String, Object> updatePrimaryEvent(
            @RequestHeader("Authorization") String authorization,
            @PathVariable("eventId") String eventId,
            @RequestBody Map<String, Object> body
    );

    @DeleteMapping("/calendars/primary/events/{eventId}")
    void deletePrimaryEvent(
            @RequestHeader("Authorization") String authorization,
            @PathVariable("eventId") String eventId
    );
}
