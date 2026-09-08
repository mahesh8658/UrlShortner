package com.example.urlshortner.model;

import java.time.Instant;

public record UrlDetails(String code, String targetUrl, Instant createdAt, Instant expiresAt,
                         boolean active, long clickCount) {
    public static UrlDetails from(ShortUrl url) {
        return new UrlDetails(url.code(), url.targetUrl(), url.createdAt(), url.expiresAt(),
                url.active(), url.clickCount());
    }
}
