package com.example.urlshortner.model;

import java.time.Instant;

public record CreateUrlResponse(
        String code,
        String shortUrl,
        String targetUrl,
        Instant createdAt,
        Instant expiresAt) {

    public static CreateUrlResponse from(ShortUrl url, String baseUrl) {
        return new CreateUrlResponse(url.code(), baseUrl + "/" + url.code(), url.targetUrl(),
                url.createdAt(), url.expiresAt());
    }
}
