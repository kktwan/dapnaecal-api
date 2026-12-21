package com.dapnaecal.api.domain.event.repository;

import com.dapnaecal.api.domain.event.entity.EventComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface EventCommentRepository extends JpaRepository<EventComment, Long> {

    @Query("select c from EventComment c join fetch c.user where c.event.id in :eventIds order by c.createdAt asc")
    List<EventComment> findByEventIdInWithUser(List<Long> eventIds);
}
