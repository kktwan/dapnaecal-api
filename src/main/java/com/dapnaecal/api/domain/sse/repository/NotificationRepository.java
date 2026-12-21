package com.dapnaecal.api.domain.sse.repository;

import com.dapnaecal.api.domain.sse.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findTop30ByUserIdOrderByCreatedAtDesc(Long userId);

    @Modifying
    @Query("update Notification n set n.read = true where n.user.id = :userId and n.read = false")
    int markAllReadByUserId(Long userId);

    @Modifying
    @Query("delete from Notification n where n.user.id = :userId")
    void deleteAllByUserId(Long userId);
}
