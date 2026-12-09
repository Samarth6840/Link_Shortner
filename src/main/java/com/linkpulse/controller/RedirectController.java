package com.linkpulse.controller;

import com.linkpulse.dto.ClickMessage;
import com.linkpulse.messaging.ClickPublisher;
import com.linkpulse.service.UrlService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;

@RestController
public class RedirectController {

    private final UrlService urlService;
    private final ClickPublisher clickPublisher;

    public RedirectController(UrlService urlService, ClickPublisher clickPublisher) {
        this.urlService = urlService;
        this.clickPublisher = clickPublisher;
    }

    @GetMapping("/{shortCode:[a-zA-Z0-9]{7}}")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode, HttpServletRequest request) {
        String originalUrl = urlService.resolveOriginalUrl(shortCode);

        ClickMessage message = new ClickMessage(
                UUID.randomUUID().toString(),
                shortCode,
                System.currentTimeMillis(),
                request.getHeader("User-Agent"),
                request.getHeader("Referer")
        );
        clickPublisher.publishClick(message);

        HttpHeaders headers = new HttpHeaders();
        headers.setLocation(URI.create(originalUrl));
        return new ResponseEntity<>(headers, HttpStatus.FOUND);
    }
}
