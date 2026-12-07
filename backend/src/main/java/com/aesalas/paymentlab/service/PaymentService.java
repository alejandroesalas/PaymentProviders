package com.aesalas.paymentlab.service;

import com.aesalas.paymentlab.domain.*;
import com.aesalas.paymentlab.provider.PaymentInit;
import com.aesalas.paymentlab.provider.PaymentProvider;
import com.aesalas.paymentlab.provider.PaymentProviderRegistry;
import com.aesalas.paymentlab.repository.OrderRepository;
import com.aesalas.paymentlab.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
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
        PaymentInit init = provider.createPayment(order);

        Payment payment = new Payment(UUID.randomUUID(), orderId, provider.type(), PaymentStatus.PENDING);
        payment.setProviderReferenceId(init.providerReferenceId());
        payment.setExternalPaymentId(init.externalPaymentId());
        payment.setInitUrl(init.initUrl());
        payment.setRawResponse(init.rawResponse());
        paymentRepo.save(payment);

        order.setStatus(OrderStatus.AWAITING_PAYMENT);

        return payment;
    }
}
