package com.codeasysolutions.pay.service;

import com.codeasysolutions.pay.domain.IdempotencyKey;
import com.codeasysolutions.pay.domain.Order;
import com.codeasysolutions.pay.domain.OrderStatus;
import com.codeasysolutions.pay.repository.IdempotencyKeyRepository;
import com.codeasysolutions.pay.repository.OrderRepository;
import com.codeasysolutions.pay.web.dto.CreateOrderRequest;
import com.codeasysolutions.pay.web.dto.OrderResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private static final int IDEMPOTENCY_TTL_HOURS = 24;

    private final OrderRepository orderRepo;
    private final IdempotencyKeyRepository idempotencyRepo;

    public OrderService(OrderRepository orderRepo, IdempotencyKeyRepository idempotencyRepo) {
        this.orderRepo = orderRepo;
        this.idempotencyRepo = idempotencyRepo;
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest req, Optional<String> idempotencyKey) {
        if (idempotencyKey.isPresent()) {
            Optional<IdempotencyKey> cached = idempotencyRepo.findById(idempotencyKey.get());
            if (cached.isPresent() && cached.get().getExpiresAt().isAfter(OffsetDateTime.now())) {
                return mapCached(cached.get().getResponseBody());
            }
        }

        Order order = new Order(
                UUID.randomUUID(),
                req.externalReference(),
                req.amount(),
                req.currency().toUpperCase(),
                OrderStatus.PENDING,
                req.description()
        );
        orderRepo.save(order);

        OrderResponse response = OrderResponse.from(order);

        idempotencyKey.ifPresent(key -> idempotencyRepo.save(new IdempotencyKey(
                key,
                order.getId(),
                serialize(response),
                OffsetDateTime.now().plusHours(IDEMPOTENCY_TTL_HOURS)
        )));

        return response;
    }

    @Transactional(readOnly = true)
    public OrderResponse getById(UUID id) {
        Order order = orderRepo.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Order not found: " + id));
        return OrderResponse.from(order);
    }

    private Map<String, Object> serialize(OrderResponse r) {
        return Map.of(
                "id", r.id().toString(),
                "externalReference", r.externalReference(),
                "amount", r.amount(),
                "currency", r.currency(),
                "status", r.status().name(),
                "description", r.description() == null ? "" : r.description(),
                "createdAt", r.createdAt().toString()
        );
    }

    @SuppressWarnings("unchecked")
    private OrderResponse mapCached(Map<String, Object> body) {
        return new OrderResponse(
                UUID.fromString((String) body.get("id")),
                (String) body.get("externalReference"),
                new java.math.BigDecimal(body.get("amount").toString()),
                (String) body.get("currency"),
                OrderStatus.valueOf((String) body.get("status")),
                (String) body.get("description"),
                OffsetDateTime.parse((String) body.get("createdAt"))
        );
    }
}
