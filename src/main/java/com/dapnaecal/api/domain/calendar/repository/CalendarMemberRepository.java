package com.dapnaecal.api.domain.calendar.repository;

import com.dapnaecal.api.domain.calendar.entity.CalendarMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CalendarMemberRepository extends JpaRepository<CalendarMember, Long> {

    @Query("select cm from CalendarMember cm join fetch cm.calendar where cm.user.id = :userId order by cm.calendar.id asc")
    List<CalendarMember> findAllByUserIdWithCalendar(Long userId);

    @Query("select cm from CalendarMember cm join fetch cm.user where cm.calendar.id in :calendarIds order by cm.joinedAt asc")
    List<CalendarMember> findAllByCalendarIdInWithUser(Collection<Long> calendarIds);

    @Query("select cm from CalendarMember cm join fetch cm.user where cm.calendar.id = :calendarId order by cm.joinedAt asc")
    List<CalendarMember> findAllByCalendarIdWithUser(Long calendarId);

    Optional<CalendarMember> findByCalendarIdAndUserId(Long calendarId, Long userId);
}
