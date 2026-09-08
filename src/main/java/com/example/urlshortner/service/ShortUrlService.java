package com.example.urlshortner.service;

import com.example.urlshortner.model.*;
import com.example.urlshortner.repository.UrlRepository;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;

@Service
public class ShortUrlService {
    private final UrlRepository repository;
    private final ShortCodeGenerator codeGenerator;
    private final AnalyticsService analyticsService;

    public ShortUrlService(UrlRepository repository, ShortCodeGenerator codeGenerator,
                           AnalyticsService analyticsService) {
        this.repository = repository;
        this.codeGenerator = codeGenerator;
        this.analyticsService = analyticsService;
    }

    public CreateUrlResponse create(CreateUrlRequest request, String idempotencyKey, String baseUrl) {
        if (idempotencyKey != null && idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must be at most 128 characters");
        }
        var existing = repository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return CreateUrlResponse.from(existing.get(), baseUrl);
        }
        validateTarget(request.targetUrl());
        if (request.expiresAt() != null && !request.expiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }
        var alias = request.customAlias();
        if (alias != null && !alias.isBlank() && !alias.matches("[A-Za-z0-9_-]{4,32}")) {
            throw new IllegalArgumentException("customAlias must contain 4-32 letters, digits, _ or -");
        }
        var code = alias == null || alias.isBlank() ? nextAvailableCode() : alias;
        if (repository.exists(code)) {
            throw new IllegalArgumentException("short code is already in use");
        }
        var url = new ShortUrl(code, request.targetUrl().trim(), Instant.now(), request.expiresAt(), true, 0);
        return CreateUrlResponse.from(repository.save(idempotencyKey, url), baseUrl);
    }

    public ShortUrl resolve(String code, String referrer) {
        var url = repository.find(code).orElseThrow(() -> new ResourceNotFoundException("short code not found"));
        if (!url.active() || url.isExpired(Instant.now())) {
            throw new ResourceNotFoundException("short code is inactive or expired");
        }
        repository.incrementClick(code);
        analyticsService.recordClick(code, referrer);
        return url;
    }

    public UrlDetails get(String code) {
        return UrlDetails.from(repository.find(code)
                .orElseThrow(() -> new ResourceNotFoundException("short code not found")));
    }

    public void delete(String code) {
        if (!repository.deactivate(code)) {
            throw new ResourceNotFoundException("short code not found");
        }
    }

    public AnalyticsSummary analytics(String code) {
        if (repository.find(code).isEmpty()) {
            throw new ResourceNotFoundException("short code not found");
        }
        return analyticsService.summarize(code);
    }

    private String nextAvailableCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            var code = codeGenerator.nextCode();
            if (!repository.exists(code)) {
                return code;
            }
        }
        throw new IllegalStateException("unable to allocate a unique short code");
    }

    private void validateTarget(String targetUrl) {
        try {
            var uri = URI.create(targetUrl.trim());
            var scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    || uri.getHost() == null) {
                throw new IllegalArgumentException("targetUrl must be an absolute HTTP(S) URL");
            }
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("targetUrl must be an absolute HTTP(S) URL");
        }
    }
}
