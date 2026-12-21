package com.dapnaecal.api.domain.ai.repository;

import com.dapnaecal.api.domain.ai.entity.AiChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface AiChatMessageRepository extends JpaRepository<AiChatMessage, Long> {

    List<AiChatMessage> findTop50ByUserIdOrderByCreatedAtDesc(Long userId);

    @Modifying
    @Query("delete from AiChatMessage m where m.user.id = :userId")
    void deleteAllByUserId(Long userId);
}
