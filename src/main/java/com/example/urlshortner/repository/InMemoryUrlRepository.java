package com.example.urlshortner.repository;

import com.example.urlshortner.model.ShortUrl;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Repository
public class InMemoryUrlRepository implements UrlRepository {
    private final ConcurrentMap<String, ShortUrl> urls = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ShortUrl> idempotentUrls = new ConcurrentHashMap<>();

    @Override
    public Optional<ShortUrl> find(String code) {
        return Optional.ofNullable(urls.get(code));
    }

    @Override
    public Optional<ShortUrl> findByIdempotencyKey(String key) {
        return key == null ? Optional.empty() : Optional.ofNullable(idempotentUrls.get(key));
    }

    @Override
    public synchronized ShortUrl save(String idempotencyKey, ShortUrl url) {
        if (idempotencyKey != null) {
            var existing = idempotentUrls.get(idempotencyKey);
            if (existing != null) {
                return existing;
            }
        }
        if (urls.putIfAbsent(url.code(), url) != null) {
            throw new IllegalStateException("short code collision");
        }
        if (idempotencyKey != null) {
            idempotentUrls.put(idempotencyKey, url);
        }
        return url;
    }

    @Override
    public boolean exists(String code) {
        return urls.containsKey(code);
    }

    @Override
    public boolean deactivate(String code) {
        return urls.computeIfPresent(code, (ignored, url) -> url.deactivated()) != null;
    }

    @Override
    public void incrementClick(String code) {
        urls.computeIfPresent(code, (ignored, url) -> url.withClick());
    }
}
