package com.dapnaecal.api.domain.event.repository;

import com.dapnaecal.api.domain.event.entity.EventReminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface EventReminderRepository extends JpaRepository<EventReminder, Long> {

    List<EventReminder> findAllByEventIdIn(Collection<Long> eventIds);

    @Modifying
    @Query("delete from EventReminder r where r.event.id = :eventId")
    void deleteAllByEventId(Long eventId);

    @Query("""
            select r from EventReminder r
            join fetch r.event e
            join fetch e.calendar c
            where r.sentAt is null
              and (e.rrule is null or e.rrule = '')
              and e.startAt >= :minStart
              and e.startAt <= :maxStart
            """)
    List<EventReminder> findUnsentCandidates(OffsetDateTime minStart, OffsetDateTime maxStart);

    @Query("""
            select r from EventReminder r
            join fetch r.event e
            join fetch e.calendar c
            where e.rrule is not null
              and e.rrule <> ''
            """)
    List<EventReminder> findRecurringReminders();
}
