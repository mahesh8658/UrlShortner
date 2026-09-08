package com.example.urlshortner.api;

import com.example.urlshortner.model.*;
import com.example.urlshortner.service.ShortUrlService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/urls")
public class UrlController {
    private final ShortUrlService service;

    public UrlController(ShortUrlService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<CreateUrlResponse> create(@Valid @RequestBody CreateUrlRequest request,
                                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                      HttpServletRequest httpRequest) {
        var baseUrl = httpRequest.getRequestURL().toString().replace("/api/v1/urls", "");
                                var created = service.create(request, idempotencyKey, baseUrl);
                                return ResponseEntity.created(URI.create(created.shortUrl())).body(created);
    }

    @GetMapping("/{code}")
    public UrlDetails get(@PathVariable String code) {
        return service.get(code);
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<Void> delete(@PathVariable String code) {
        service.delete(code);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{code}/analytics")
    public AnalyticsSummary analytics(@PathVariable String code) {
        return service.analytics(code);
    }
}
