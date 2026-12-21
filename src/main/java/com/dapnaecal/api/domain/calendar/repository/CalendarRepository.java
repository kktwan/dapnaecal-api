package com.dapnaecal.api.domain.calendar.repository;

import com.dapnaecal.api.domain.calendar.entity.Calendar;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CalendarRepository extends JpaRepository<Calendar, Long> {
    Optional<Calendar> findByInviteCode(String inviteCode);
}
