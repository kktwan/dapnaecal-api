package com.dapnaecal.api.domain.event.repository;

import com.dapnaecal.api.domain.event.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long> {

    Optional<Event> findByCalendarIdAndGoogleEventId(Long calendarId, String googleEventId);

    List<Event> findAllByCalendarIdAndGoogleEventIdIsNotNull(Long calendarId);
}
