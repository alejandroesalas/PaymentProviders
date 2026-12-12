# 06. Crear orden y pagar con Bold (Payment Links)

Soporta tarjeta, PSE, Nequi, Botón Bancolombia, QR. Todas pasan por el mismo link.

Implementación:
- Checkout vía **Payment Links API** (`POST /online/link/v1`).
- Autenticación: header `Authorization: x-api-key <identity>` (el `x-api-key` va **dentro del valor** del header, no como header aparte).
- Webhook **sí trae el estado** en `type` (`SALE_APPROVED`, `SALE_REJECTED`, etc.) y nuestra referencia local en `data.metadata.reference`. No requiere llamada extra a Bold.
- Firma `x-bold-signature` con `hex(HMAC-SHA256(secret, base64(rawBody)))` — Base64 **antes** de HMAC.

```mermaid
sequenceDiagram
    autonumber
    actor U as Usuario
    participant F as Frontend
    participant B as Backend
    participant DB as PostgreSQL
    participant BL as Bold

    U->>F: Clic en Comprar
    F->>B: POST /api/orders
    B->>DB: INSERT order status=PENDING
    B-->>F: 201 {orderId, status: PENDING}

    U->>F: Elige Bold
    F->>B: POST /api/orders/{id}/payments provider=BOLD

    alt Primer intento
        B->>BL: POST /online/link/v1<br/>Authorization: x-api-key IDENTITY<br/>body: {amount_type:CLOSE, amount:{currency,total_amount},<br/>reference: orderId, callback_url}
        BL-->>B: {payload: {payment_link: LNK..., url: checkout.bold.co/LNK...}}
        B->>DB: INSERT payment (provider_reference_id = LNK...)<br/>order.status = AWAITING_PAYMENT
    else Segundo clic (double-click)
        B->>DB: Reutiliza Payment PENDING (no llama a Bold)
    end

    B-->>F: 200 {paymentId, providerReferenceId: LNK..., initUrl: checkout.bold.co/LNK..., status: PENDING}

    F->>U: Redirige a checkout de Bold
    U->>BL: Paga (tarjeta, PSE, Nequi, etc.)
    BL-->>U: Redirige a callback_url

    U->>F: Abre página de retorno
    loop Polling hasta estado final (fallback si webhook no llega)
        F->>B: GET /api/orders/{id}
        B-->>F: {status}
    end

    Note over BL,B: Asincronía — notificación server-to-server
    BL-)B: POST /webhooks/BOLD<br/>x-bold-signature<br/>body (CloudEvents): {id, type:SALE_APPROVED,<br/>subject: transactionId, data:{metadata:{reference: orderId}}}

    B->>B: 1) base64(rawBody)<br/>2) hex(HMAC-SHA256(secret, base64Body))<br/>3) compara timing-safe vs x-bold-signature
    alt Firma inválida
        B-->>BL: 401 Unauthorized
    else Firma válida
        B->>DB: INSERT webhook_event (UNIQUE provider+event_id)
        alt Evento duplicado (mismo id)
            B-->>BL: 200 OK (ignorado)
        else Evento nuevo
            Note over B: status y externalReference ya vienen en el webhook<br/>NO se llama a GET /online/link/v1/{id}
            B->>DB: payment.status + order.status<br/>SALE_APPROVED→PAID, SALE_REJECTED→FAILED,<br/>VOID_APPROVED→FAILED, VOID_REJECTED→no cambia
            B-->>BL: 200 OK
        end
    end
```

Notas:

- La URL de webhook se configura **globalmente** en el dashboard Bold (Panel de Comercios → Integraciones → Configurar webhook). No va en el body del create-link.
- `callback_url` del request es el redirect del **browser** tras pagar, no la URL del webhook.
- `reference` en el request ↔ `data.metadata.reference` en el webhook ↔ nuestro `order.id` UUID.
- Bold responde con HTTP 200 (no 201) al crear el link. El pago solo se materializa cuando el usuario paga realmente.
- La firma Bold incluye un paso de **Base64 antes del HMAC** que no es estándar. Reproducir exactamente: `hex(hmac_sha256(secret, base64(rawBody)))`.
- Fallback `GET /online/link/v1/{id}` existe para el job de conciliación (ver diagrama 04). En el flujo de webhook no se usa porque el estado ya viene embebido.

## Comparación con Mercado Pago (diagrama 01)

| Aspecto | Mercado Pago | Bold |
|---|---|---|
| Endpoint create | `POST /v1/orders` | `POST /online/link/v1` |
| Auth header | `Authorization: Bearer <token>` | `Authorization: x-api-key <identity>` |
| Webhook trae estado | No (solo "cambió X") | Sí (`type` = evento) |
| Webhook trae ref local | No | Sí (`data.metadata.reference`) |
| Llamada extra post-webhook | `GET /v1/payments/{id}` | Ninguna |
| Firma header | `x-signature: ts=...,v1=...` | `x-bold-signature: <hex>` |
| Firma algoritmo | `hmac_sha256(secret, "id:...;request-id:...;ts:...;")` | `hmac_sha256(secret, base64(rawBody))` |
| Idempotency key | `X-Idempotency-Key` (soportado) | No documentado |

Esa asimetría es por lo que el SPI `ProviderWebhookEvent` tiene `status` y `externalReference` **nullable**: MP pasa null en ambos y el `WebhookService` cae al `fetchDetails`; Bold pasa ambos filled y se salta esa llamada.
