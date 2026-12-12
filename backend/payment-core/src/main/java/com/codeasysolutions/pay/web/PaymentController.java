package com.codeasysolutions.pay.web;

import com.codeasysolutions.pay.domain.Payment;
import com.codeasysolutions.pay.service.PaymentService;
import com.codeasysolutions.pay.web.dto.InitiatePaymentRequest;
import com.codeasysolutions.pay.web.dto.InitiatePaymentResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders/{orderId}/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<InitiatePaymentResponse> initiate(
            @PathVariable UUID orderId,
            @Valid @RequestBody InitiatePaymentRequest request) {
        Payment payment = paymentService.initiate(orderId, request.provider());
        return ResponseEntity.ok(InitiatePaymentResponse.from(payment));
    }
}
