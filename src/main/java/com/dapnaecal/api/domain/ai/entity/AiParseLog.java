package com.dapnaecal.api.domain.ai.entity;

import com.dapnaecal.api.domain.user.entity.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;

@Entity
@Table(name = "ai_parse_logs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiParseLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "raw_input", nullable = false, columnDefinition = "TEXT")
    private String rawInput;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "parsed_result", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> parsedResult;

    @Column(nullable = false, length = 30)
    private String provider;

    @Column(nullable = false)
    private boolean accepted = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Builder
    public AiParseLog(User user, String rawInput, Map<String, Object> parsedResult, String provider) {
        this.user = user;
        this.rawInput = rawInput;
        this.parsedResult = parsedResult;
        this.provider = provider;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = OffsetDateTime.now();
    }
}
