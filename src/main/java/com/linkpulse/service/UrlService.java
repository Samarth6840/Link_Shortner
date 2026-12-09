package com.linkpulse.service;

import com.linkpulse.dto.AnalyticsResponse;
import com.linkpulse.dto.CreateUrlRequest;
import com.linkpulse.dto.CreateUrlResponse;
import com.linkpulse.entity.ClickEvent;
import com.linkpulse.entity.ShortUrl;
import com.linkpulse.exception.NotFoundException;
import com.linkpulse.repository.ClickEventRepository;
import com.linkpulse.repository.ShortUrlRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class UrlService {

    private static final Logger log = LoggerFactory.getLogger(UrlService.class);
    private static final String BASE62 = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int CODE_LENGTH = 7;
    private static final int MAX_COLLISION_RETRIES = 5;
    private static final String REDIS_KEY_PREFIX = "url:";
    private static final Duration CACHE_TTL = Duration.ofHours(1);

    private final ShortUrlRepository shortUrlRepository;
    private final ClickEventRepository clickEventRepository;
    private final StringRedisTemplate redisTemplate;
    private final SecureRandom random = new SecureRandom();

    public UrlService(ShortUrlRepository shortUrlRepository,
                      ClickEventRepository clickEventRepository,
                      StringRedisTemplate redisTemplate) {
        this.shortUrlRepository = shortUrlRepository;
        this.clickEventRepository = clickEventRepository;
        this.redisTemplate = redisTemplate;
    }

    public CreateUrlResponse createShortUrl(CreateUrlRequest request) {
        String originalUrl = request.getUrl().trim();
        validateUrl(originalUrl);

        for (int attempt = 1; attempt <= MAX_COLLISION_RETRIES; attempt++) {
            String shortCode = generateCode();
            ShortUrl shortUrl = new ShortUrl(shortCode, originalUrl, LocalDateTime.now());
            try {
                shortUrlRepository.save(shortUrl);
                String fullShortUrl = buildShortUrl(shortCode);
                return new CreateUrlResponse(shortCode, fullShortUrl, originalUrl);
            } catch (DataIntegrityViolationException e) {
                log.warn("Short code collision for code={}, attempt={}/{}", shortCode, attempt, MAX_COLLISION_RETRIES);
                if (attempt == MAX_COLLISION_RETRIES) {
                    throw new IllegalStateException("Could not generate a unique short code. Please try again.");
                }
            }
        }
        throw new IllegalStateException("Could not generate a unique short code. Please try again.");
    }

    public String resolveOriginalUrl(String shortCode) {
        String cacheKey = REDIS_KEY_PREFIX + shortCode;

        try {
            String cachedUrl = redisTemplate.opsForValue().get(cacheKey);
            if (cachedUrl != null) {
                log.info("CACHE HIT shortCode={}", shortCode);
                return cachedUrl;
            }
            log.info("CACHE MISS shortCode={}", shortCode);
        } catch (Exception e) {
            log.warn("Redis unavailable during GET for shortCode={}: {}", shortCode, e.getMessage());
        }

        ShortUrl shortUrl = shortUrlRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new NotFoundException("Short code not found: " + shortCode));

        try {
            redisTemplate.opsForValue().set(cacheKey, shortUrl.getOriginalUrl(), CACHE_TTL);
        } catch (Exception e) {
            log.warn("Redis unavailable during SET for shortCode={}: {}", shortCode, e.getMessage());
        }

        return shortUrl.getOriginalUrl();
    }

    public ShortUrl getByShortCodeOrThrow(String shortCode) {
        return shortUrlRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new NotFoundException("Short code not found: " + shortCode));
    }

    public AnalyticsResponse getAnalytics(String shortCode) {
        getByShortCodeOrThrow(shortCode);

        long totalClicks = clickEventRepository.countByShortCode(shortCode);
        List<ClickEvent> recent = clickEventRepository.findTop10ByShortCodeOrderByClickedAtDesc(shortCode);

        List<AnalyticsResponse.ClickInfo> recentClicks = recent.stream()
                .map(event -> new AnalyticsResponse.ClickInfo(
                        event.getClickedAt(),
                        event.getUserAgent(),
                        event.getReferrer()
                ))
                .toList();

        return new AnalyticsResponse(shortCode, totalClicks, recentClicks);
    }

    private void validateUrl(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                throw new IllegalArgumentException("URL must start with http:// or https://");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IllegalArgumentException("URL must contain a valid host");
            }
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("URL is malformed: " + e.getMessage());
        }
    }

    private String generateCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            int index = random.nextInt(BASE62.length());
            sb.append(BASE62.charAt(index));
        }
        return sb.toString();
    }

    private String buildShortUrl(String shortCode) {
        String baseUrl = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        return baseUrl + "/" + shortCode;
    }
}
