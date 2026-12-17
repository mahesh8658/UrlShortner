package com.example.urlshortner.repository;

import com.example.urlshortner.model.ShortUrl;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InMemoryUrlRepositoryTest {
    @Test
    void concurrentSavesWithSameIdempotencyKeyReturnTheOriginalUrl() throws Exception {
        var repository = new InMemoryUrlRepository();
        var first = new ShortUrl("first123", "https://example.com/first", Instant.now(), null, true, 0);
        var second = new ShortUrl("second12", "https://example.com/second", Instant.now(), null, true, 0);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstSave = executor.submit(() -> {
                start.await();
                return repository.save("same-request", first);
            });
            var secondSave = executor.submit(() -> {
                start.await();
                return repository.save("same-request", second);
            });
            start.countDown();

            var firstResult = firstSave.get();
            var secondResult = secondSave.get();

            assertEquals(firstResult, secondResult);
            assertEquals(firstResult, repository.findByIdempotencyKey("same-request").orElseThrow());
        }
    }
}
