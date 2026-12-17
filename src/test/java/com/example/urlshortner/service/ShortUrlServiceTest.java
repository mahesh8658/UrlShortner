package com.example.urlshortner.service;

import com.example.urlshortner.model.CreateUrlRequest;
import com.example.urlshortner.model.ShortUrl;
import com.example.urlshortner.repository.UrlRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShortUrlServiceTest {
    @Mock UrlRepository repository;
    @Mock ShortCodeGenerator codeGenerator;

    private ShortUrlService service(AnalyticsService analytics) {
        return new ShortUrlService(repository, codeGenerator, analytics);
    }

    @Test
    void createsAndReplaysAnIdempotentRequest() {
        var saved = new ShortUrl("abc1234", "https://example.com", Instant.now(), null, true, 0);
        doReturn(Optional.empty(), Optional.of(saved)).when(repository).findByIdempotencyKey("request-1");
        when(repository.exists("abc1234")).thenReturn(false);
        when(codeGenerator.nextCode()).thenReturn("abc1234");
        when(repository.save(eq("request-1"), any())).thenReturn(saved);
        var service = service(new AnalyticsService());
        var request = new CreateUrlRequest("https://example.com", null, null);

        var first = service.create(request, "request-1", "http://localhost:8080");
        var second = service.create(request, "request-1", "http://localhost:8080");

        assertEquals(first, second);
        verify(repository, times(1)).save(eq("request-1"), any());
    }

    @Test
    void rejectsNonHttpTargets() {
        var service = service(new AnalyticsService());
        var request = new CreateUrlRequest("file:///etc/passwd", null, null);

        assertThrows(IllegalArgumentException.class,
                () -> service.create(request, null, "http://localhost:8080"));
        verifyNoInteractions(codeGenerator);
    }

    @Test
    void acceptsCustomAliasesAndRejectsExpiredUrls() {
        when(repository.exists("promo_123")).thenReturn(false);
        when(repository.save(eq("request-2"), any())).thenAnswer(invocation -> invocation.getArgument(1));
        var service = service(new AnalyticsService());

        var created = service.create(new CreateUrlRequest("https://example.com", "promo_123", null),
                "request-2", "http://localhost:8080");

        assertEquals("promo_123", created.code());
        var expiredRequest = new CreateUrlRequest("https://example.com", null,
                Instant.now().minusSeconds(1));
        assertThrows(IllegalArgumentException.class,
                () -> service.create(expiredRequest, null, "http://localhost:8080"));
    }

    @Test
    void recordsAnalyticsWhenResolving() {
        var url = new ShortUrl("abc1234", "https://example.com", Instant.now(), null, true, 0);
        when(repository.find("abc1234")).thenReturn(Optional.of(url));
        var analytics = new AnalyticsService();
        var service = service(analytics);

        assertEquals("https://example.com", service.resolve("abc1234", "newsletter").targetUrl());
        var summary = analytics.summarize("abc1234");
        assertEquals(1, summary.totalClicks());
        assertEquals(1, summary.clicksByReferrer().get("newsletter"));
        verify(repository).incrementClick("abc1234");
    }
}
