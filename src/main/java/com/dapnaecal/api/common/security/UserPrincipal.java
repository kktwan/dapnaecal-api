package com.dapnaecal.api.common.security;

public record UserPrincipal(
        Long userId,
        String email,
        String role
) {}
