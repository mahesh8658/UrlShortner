package com.example.urlshortner.model;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateUrlRequest(
        @Size(max = 2048) String targetUrl,
        @Size(max = 32) String customAlias,
        Instant expiresAt) {

    @AssertTrue(message = "targetUrl is required")
    public boolean hasTargetUrl() {
        return targetUrl != null && !targetUrl.isBlank();
    }
}
