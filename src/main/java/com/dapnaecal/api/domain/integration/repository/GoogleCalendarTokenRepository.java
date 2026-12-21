package com.dapnaecal.api.domain.integration.repository;

import com.dapnaecal.api.domain.integration.entity.GoogleCalendarToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface GoogleCalendarTokenRepository extends JpaRepository<GoogleCalendarToken, Long> {

    @Query("select t from GoogleCalendarToken t left join fetch t.calendar where t.user.id = :userId")
    Optional<GoogleCalendarToken> findByUserIdWithCalendar(Long userId);

    void deleteByUserId(Long userId);
}
