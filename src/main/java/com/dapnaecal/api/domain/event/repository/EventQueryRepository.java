package com.dapnaecal.api.domain.event.repository;

import com.dapnaecal.api.domain.event.entity.Event;
import com.dapnaecal.api.domain.event.entity.QEvent;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class EventQueryRepository {

    private final JPAQueryFactory queryFactory;

    public List<Event> findByRangeAndFilter(
            List<Long> calendarIds,
            OffsetDateTime from,
            OffsetDateTime to,
            String keyword
    ) {
        QEvent event = QEvent.event;
        BooleanBuilder predicate = new BooleanBuilder();

        if (calendarIds != null && !calendarIds.isEmpty()) {
            predicate.and(event.calendar.id.in(calendarIds));
        }
        if (from != null && to != null) {
            // 기간 겹침(overlap) 조건: startAt <= to AND endAt >= from
            predicate.and(event.startAt.loe(to).and(event.endAt.goe(from)));
        }
        if (StringUtils.hasText(keyword)) {
            predicate.and(
                    event.title.containsIgnoreCase(keyword)
                            .or(event.location.containsIgnoreCase(keyword))
                            .or(event.description.containsIgnoreCase(keyword))
            );
        }

        return queryFactory
                .selectFrom(event)
                .where(predicate)
                .orderBy(event.startAt.asc(), event.id.asc())
                .fetch();
    }
}
