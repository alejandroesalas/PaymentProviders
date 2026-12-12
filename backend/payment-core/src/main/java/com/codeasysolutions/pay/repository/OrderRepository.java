package com.codeasysolutions.pay.repository;

import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    Optional<Order> findByExternalReference(String externalReference);
    List<Order> findByStatus(OrderStatus status);
}
