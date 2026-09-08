package com.example.urlshortner.model;

import java.time.Instant;

public record ShortUrl(
        String code,
        String targetUrl,
        Instant createdAt,
        Instant expiresAt,
        boolean active,
        long clickCount) {

    public boolean isExpired(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }

    public ShortUrl withClick() {
        return new ShortUrl(code, targetUrl, createdAt, expiresAt, active, clickCount + 1);
    }

    public ShortUrl deactivated() {
        return new ShortUrl(code, targetUrl, createdAt, expiresAt, false, clickCount);
    }
}
