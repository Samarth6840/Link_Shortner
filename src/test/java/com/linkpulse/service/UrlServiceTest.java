package com.linkpulse.service;

import com.linkpulse.dto.AnalyticsResponse;
import com.linkpulse.dto.CreateUrlRequest;
import com.linkpulse.dto.CreateUrlResponse;
import com.linkpulse.entity.ClickEvent;
import com.linkpulse.entity.ShortUrl;
import com.linkpulse.exception.NotFoundException;
import com.linkpulse.repository.ClickEventRepository;
import com.linkpulse.repository.ShortUrlRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    @Mock
    private ShortUrlRepository shortUrlRepository;

    @Mock
    private ClickEventRepository clickEventRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        urlService = new UrlService(shortUrlRepository, clickEventRepository, redisTemplate);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(8080);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void createShortUrl_savesAndReturnsResponse() {
        when(shortUrlRepository.save(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CreateUrlResponse response = urlService.createShortUrl(new CreateUrlRequest("https://example.com/path"));

        assertNotNull(response.getShortCode());
        assertEquals(7, response.getShortCode().length());
        assertTrue(response.getShortCode().matches("[a-zA-Z0-9]{7}"));
        assertEquals("https://example.com/path", response.getOriginalUrl());
        assertEquals("http://localhost:8080/" + response.getShortCode(), response.getShortUrl());

        ArgumentCaptor<ShortUrl> captor = ArgumentCaptor.forClass(ShortUrl.class);
        verify(shortUrlRepository).save(captor.capture());
        assertEquals("https://example.com/path", captor.getValue().getOriginalUrl());
        assertNotNull(captor.getValue().getCreatedAt());
    }

    @Test
    void createShortUrl_rejectsNonHttpUrl() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> urlService.createShortUrl(new CreateUrlRequest("ftp://example.com/file")));
        assertEquals("URL must start with http:// or https://", ex.getMessage());
        verify(shortUrlRepository, never()).save(any());
    }

    @Test
    void createShortUrl_rejectsMalformedUrl() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> urlService.createShortUrl(new CreateUrlRequest("http://")));
        assertTrue(ex.getMessage().contains("host") || ex.getMessage().contains("malformed"));
        verify(shortUrlRepository, never()).save(any());
    }

    @Test
    void createShortUrl_retriesOnCollisionThenSucceeds() {
        when(shortUrlRepository.save(any(ShortUrl.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateUrlResponse response = urlService.createShortUrl(new CreateUrlRequest("https://example.com"));

        assertNotNull(response.getShortCode());
        verify(shortUrlRepository, times(2)).save(any(ShortUrl.class));
    }

    @Test
    void createShortUrl_failsAfterMaxCollisions() {
        when(shortUrlRepository.save(any(ShortUrl.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> urlService.createShortUrl(new CreateUrlRequest("https://example.com")));

        assertTrue(ex.getMessage().contains("Could not generate a unique short code"));
        verify(shortUrlRepository, times(5)).save(any(ShortUrl.class));
    }

    @Test
    void resolveOriginalUrl_cacheHit_returnsCachedValue() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("url:abc1234")).thenReturn("https://cached.example.com");

        String result = urlService.resolveOriginalUrl("abc1234");

        assertEquals("https://cached.example.com", result);
        verify(shortUrlRepository, never()).findByShortCode(anyString());
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void resolveOriginalUrl_cacheMiss_loadsFromDbAndCaches() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("url:abc1234")).thenReturn(null);
        when(shortUrlRepository.findByShortCode("abc1234"))
                .thenReturn(Optional.of(new ShortUrl("abc1234", "https://db.example.com", LocalDateTime.now())));

        String result = urlService.resolveOriginalUrl("abc1234");

        assertEquals("https://db.example.com", result);
        verify(shortUrlRepository).findByShortCode("abc1234");
        verify(valueOperations).set("url:abc1234", "https://db.example.com", Duration.ofHours(1));
    }

    @Test
    void resolveOriginalUrl_unknownCode_throwsNotFound() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("url:missing")).thenReturn(null);
        when(shortUrlRepository.findByShortCode("missing")).thenReturn(Optional.empty());

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> urlService.resolveOriginalUrl("missing"));

        assertTrue(ex.getMessage().contains("missing"));
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void resolveOriginalUrl_redisDown_fallsBackToDatabase() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("url:abc1234")).thenThrow(new RuntimeException("redis down"));
        when(shortUrlRepository.findByShortCode("abc1234"))
                .thenReturn(Optional.of(new ShortUrl("abc1234", "https://db.example.com", LocalDateTime.now())));
        doThrow(new RuntimeException("redis down")).when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        String result = urlService.resolveOriginalUrl("abc1234");

        assertEquals("https://db.example.com", result);
        verify(shortUrlRepository).findByShortCode("abc1234");
    }

    @Test
    void getAnalytics_returnsCountsAndRecentClicks() {
        when(shortUrlRepository.findByShortCode("abc1234"))
                .thenReturn(Optional.of(new ShortUrl("abc1234", "https://example.com", LocalDateTime.now())));
        when(clickEventRepository.countByShortCode("abc1234")).thenReturn(2L);
        when(clickEventRepository.findTop10ByShortCodeOrderByClickedAtDesc("abc1234"))
                .thenReturn(List.of(
                        new ClickEvent("m2", "abc1234", LocalDateTime.now(), "agent-2", "https://ref2"),
                        new ClickEvent("m1", "abc1234", LocalDateTime.now().minusMinutes(1), "agent-1", "https://ref1")
                ));

        AnalyticsResponse response = urlService.getAnalytics("abc1234");

        assertEquals("abc1234", response.getShortCode());
        assertEquals(2L, response.getTotalClicks());
        assertEquals(2, response.getRecentClicks().size());
        assertEquals("agent-2", response.getRecentClicks().get(0).getUserAgent());
    }

    @Test
    void getAnalytics_unknownCode_throwsNotFound() {
        when(shortUrlRepository.findByShortCode("missing")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> urlService.getAnalytics("missing"));
        verify(clickEventRepository, never()).countByShortCode(anyString());
    }
}
