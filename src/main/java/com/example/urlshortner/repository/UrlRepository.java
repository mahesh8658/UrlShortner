package com.example.urlshortner.repository;

import com.example.urlshortner.model.ShortUrl;

import java.util.Optional;

public interface UrlRepository {
    Optional<ShortUrl> find(String code);
    Optional<ShortUrl> findByIdempotencyKey(String key);
    ShortUrl save(String idempotencyKey, ShortUrl url);
    boolean exists(String code);
    boolean deactivate(String code);
    void incrementClick(String code);
}
