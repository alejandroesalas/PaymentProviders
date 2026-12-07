package com.aesalas.paymentlab.repository;

import com.aesalas.paymentlab.domain.Payment;
import com.aesalas.paymentlab.domain.PaymentStatus;
import com.aesalas.paymentlab.domain.ProviderType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    List<Payment> findByOrderId(UUID orderId);
    List<Payment> findByStatus(PaymentStatus status);
    Optional<Payment> findByProviderAndExternalPaymentId(ProviderType provider, String externalPaymentId);
    Optional<Payment> findFirstByOrderIdAndProviderAndStatus(UUID orderId, ProviderType provider, PaymentStatus status);
}
