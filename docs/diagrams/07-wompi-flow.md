# 07. Crear orden y pagar con Wompi (Web Checkout)

Soporta tarjeta, PSE, Nequi, Bancolombia Transfer, Botón Bancolombia. Todo pasa por la misma URL firmada.

Implementación:
- Checkout vía **Web Checkout** (URL firmada hacia `https://checkout.wompi.co/p/`).
- **No hay HTTP call al crear el pago**: el backend construye la URL con `public-key`, `amount-in-cents`, `reference` (nuestro `order.id` UUID) y `signature:integrity`. El browser se redirige directamente.
- Firma de integridad outbound: `hex(SHA-256(reference + amountInCents + currency + integritySecret))` — SHA-256 plano, **sin HMAC** (el secreto va concatenado, no como llave).
- Webhook **sí trae el estado** en `data.transaction.status` y nuestra referencia local en `data.transaction.reference`. No requiere llamada extra a Wompi.
- Firma webhook `signature.checksum` en el **body** (no header): `hex(SHA-256(concat(values de signature.properties) + timestamp + eventsSecret))`.

```mermaid
sequenceDiagram
    autonumber
    actor U as Usuario
    participant F as Frontend
    participant B as Backend
    participant DB as PostgreSQL
    participant WO as Wompi

    U->>F: Clic en Comprar
    F->>B: POST /api/orders
    B->>DB: INSERT order status=PENDING
    B-->>F: 201 {orderId, status: PENDING}

    U->>F: Elige Wompi
    F->>B: POST /api/orders/{id}/payments provider=WOMPI

    alt Primer intento
        Note over B: NO se llama a Wompi.<br/>Solo se calcula la firma y se arma la URL.
        B->>B: 1) amountInCents = order.amount * 100<br/>2) sig = hex(SHA-256(orderId + amountInCents + COP + integritySecret))<br/>3) url = checkout.wompi.co/p/?public-key=...&reference=orderId&signature:integrity=sig&...
        B->>DB: INSERT payment (provider_reference_id = orderId)<br/>order.status = AWAITING_PAYMENT
    else Segundo clic (double-click)
        B->>DB: Reutiliza Payment PENDING (misma URL)
    end

    B-->>F: 200 {paymentId, providerReferenceId: orderId, initUrl: checkout.wompi.co/p/?..., status: PENDING}

    F->>U: Redirige a checkout de Wompi
    U->>WO: Paga (tarjeta, PSE, Nequi, etc.)
    WO-->>U: Redirige a redirect-url con ?id=TX&env=test

    U->>F: Abre página de retorno
    loop Polling hasta estado final (fallback si webhook no llega)
        F->>B: GET /api/orders/{id}
        B-->>F: {status}
    end

    Note over WO,B: Asincronía — notificación server-to-server
    WO-)B: POST /webhooks/WOMPI<br/>body: {event:transaction.updated,<br/>data:{transaction:{id,status:APPROVED,reference:orderId,amount_in_cents}},<br/>signature:{properties:[...], checksum},<br/>timestamp, environment}

    B->>B: 1) concat valores de properties (dotted-path en data)<br/>2) + timestamp + eventsSecret<br/>3) hex(SHA-256(concat))<br/>4) compara timing-safe vs signature.checksum
    alt Firma inválida
        B-->>WO: 401 Unauthorized
    else Firma válida
        Note over B: eventId sintético = transactionId + "_" + status + "_" + timestamp<br/>(Wompi no envía un id top-level)
        B->>DB: INSERT webhook_event (UNIQUE provider+event_id)
        alt Evento duplicado (mismo id sintético)
            B-->>WO: 200 OK (ignorado)
        else Evento nuevo
            Note over B: status y externalReference ya vienen en el webhook<br/>NO se llama a GET /transactions/{id}
            B->>DB: payment.status + order.status<br/>APPROVED→PAID, DECLINED/ERROR→FAILED,<br/>VOIDED→FAILED, PENDING→no cambia
            B-->>WO: 200 OK
        end
    end
```

Notas:

- La URL del webhook se configura **globalmente** en el dashboard Wompi. No va en la URL de Web Checkout (allí solo va `redirect-url`, que es el redirect del browser).
- `reference` en la URL de checkout ↔ `data.transaction.reference` en el webhook ↔ nuestro `order.id` UUID. Correlación directa, sin lookups auxiliares.
- Wompi **no acepta una referencia custom** en `POST /payment_links`; la única forma de preservar `order.id` como anchor es usar Web Checkout (URL firmada), no Payment Links.
- La firma Wompi usa **SHA-256 plano**, no HMAC: el secreto va al final del string a hashear, no como llave del MAC. Es menos resistente a extension attacks, pero Wompi la elige porque el frontend también la calcula y HMAC requeriría guardar la llave en el cliente.
- El `amount_in_cents` espera **centavos** (para COP = pesos × 100). Nuestro `Order.amount` es `BigDecimal(precision=12, scale=2)` en unidades mayores, así que se multiplica por 100 en el provider.
- Wompi no envía un `eventId` top-level en el webhook. Sintetizamos uno con `transactionId + status + timestamp` para alimentar el `UNIQUE(provider,event_id)` del `webhook_events`.
- Fallback `GET /v1/transactions/{id}` (con `Authorization: Bearer <privateKey>`) existe para el job de conciliación (ver diagrama 04). En el flujo de webhook no se usa porque el estado ya viene embebido.

## Comparación con Mercado Pago (01) y Bold (06)

| Aspecto | Mercado Pago | Bold | Wompi |
|---|---|---|---|
| Endpoint create | `POST /v1/orders` | `POST /online/link/v1` | **Ninguno** (URL firmada client-side) |
| Auth header | `Authorization: Bearer <token>` | `Authorization: x-api-key <identity>` | `Authorization: Bearer <privateKey>` (solo para `GET /transactions/{id}`) |
| Webhook trae estado | No (solo "cambió X") | Sí (`type` = evento) | Sí (`data.transaction.status`) |
| Webhook trae ref local | No | Sí (`data.metadata.reference`) | Sí (`data.transaction.reference`) |
| Llamada extra post-webhook | `GET /v1/payments/{id}` | Ninguna | Ninguna |
| Dónde viaja la firma | Header `x-signature: ts=...,v1=...` | Header `x-bold-signature: <hex>` | **Body** `signature.checksum` |
| Firma algoritmo | `hmac_sha256(secret, "id:...;request-id:...;ts:...;")` | `hmac_sha256(secret, base64(rawBody))` | `sha256(concat(values) + timestamp + secret)` (sin HMAC) |
| Firma outbound | — | — | `sha256(reference + amountCents + currency + integritySecret)` en URL |
| EventId uniqueness | `id` en query | `id` top-level en body | **Sintético** (`txId_status_ts`) |
| Idempotency key | `X-Idempotency-Key` (soportado) | No documentado | No documentado |

Wompi encaja limpio en el SPI aunque no haya POST al crear: el contrato `PaymentProvider.createPayment` solo exige devolver un `PaymentInit` con `initUrl`, no obliga a que haya existido una llamada HTTP. Es la primera demostración del repo de un provider URL-signed-only, y la razón por la que el SPI vale la pena abstraer a tres pasarelas distintas.
