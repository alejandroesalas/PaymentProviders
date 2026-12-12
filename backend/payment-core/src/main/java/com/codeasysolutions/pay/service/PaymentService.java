package com.codeasysolutions.pay.service;

import com.codeasysolutions.pay.domain.*;
import com.codeasysolutions.pay.provider.PaymentInit;
import com.codeasysolutions.pay.provider.PaymentProvider;
import com.codeasysolutions.pay.provider.PaymentProviderRegistry;
import com.codeasysolutions.pay.repository.OrderRepository;
import com.codeasysolutions.pay.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private final OrderRepository orderRepo;
    private final PaymentRepository paymentRepo;
    private final PaymentProviderRegistry providers;

    public PaymentService(OrderRepository orderRepo, PaymentRepository paymentRepo,
                          PaymentProviderRegistry providers) {
        this.orderRepo = orderRepo;
        this.paymentRepo = paymentRepo;
        this.providers = providers;
    }

    @Transactional
    public Payment initiate(UUID orderId, ProviderType providerType) {
        Order order = orderRepo.findById(orderId)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + orderId));

        if (order.getStatus() != OrderStatus.PENDING && order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new IllegalStateException(
                    "Order " + orderId + " cannot be paid, current status: " + order.getStatus());
        }

        PaymentProvider provider = providers.get(providerType);

        // Application-level idempotency: if there is already a PENDING payment attempt
        // for this (order, provider), reuse it instead of creating a second resource
        // at the gateway. Protects against duplicate POST /api/orders/{id}/payments
        // from UI double-click or client retry (the gateway's X-Idempotency-Key only
        // catches lower-level duplicates within a single attempt).
        Optional<Payment> existing = paymentRepo.findFirstByOrderIdAndProviderAndStatus(
                orderId, provider.type(), PaymentStatus.PENDING);
        if (existing.isPresent()) {
            return existing.get();
        }

        // payment.id doubles as the X-Idempotency-Key sent to the gateway, so a retried
        // HTTP call within this attempt won't create a second resource at the provider.
        UUID paymentId = UUID.randomUUID();
        PaymentInit init = provider.createPayment(order, paymentId);

        Payment payment = new Payment(paymentId, orderId, provider.type(), PaymentStatus.PENDING);
        payment.setProviderReferenceId(init.providerReferenceId());
        payment.setExternalPaymentId(init.externalPaymentId());
        payment.setInitUrl(init.initUrl());
        payment.setRawResponse(init.rawResponse());
        paymentRepo.save(payment);

        order.setStatus(OrderStatus.AWAITING_PAYMENT);

        return payment;
    }
}
