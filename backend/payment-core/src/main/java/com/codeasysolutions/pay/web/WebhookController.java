package com.codeasysolutions.pay.web;

import com.codeasysolutions.pay.domain.ProviderType;
import com.codeasysolutions.pay.service.WebhookService;
import com.codeasysolutions.pay.service.WebhookService.WebhookOutcome;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webhooks")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping(path = "/{provider}", consumes = "application/json")
    public ResponseEntity<Void> receive(
            @PathVariable ProviderType provider,
            @RequestHeader HttpHeaders headers,
            @RequestBody String body) {
        WebhookOutcome outcome = webhookService.process(provider, headers, body);
        return switch (outcome) {
            case ACCEPTED, DUPLICATE -> ResponseEntity.ok().build();
            case INVALID_SIGNATURE   -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        };
    }
}
