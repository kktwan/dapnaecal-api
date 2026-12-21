package com.dapnaecal.api.domain.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "dapnaecal.oauth")
public record OAuthProperties(
        ProviderConfig kakao,
        ProviderConfig google
) {
    public record ProviderConfig(
            String clientId,
            String clientSecret,
            String redirectUri
    ) {}
}
