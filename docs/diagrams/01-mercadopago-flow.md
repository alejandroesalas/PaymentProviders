# 01. Crear orden y pagar con Mercado Pago (Orders API)

Aplica a tarjeta y a PSE. En PSE el pago suele quedar **pendiente** hasta que el banco confirma.

Implementación:
- Checkout vía **Orders API** (`POST /v1/orders`), no la antigua Preferences API.
- Webhook **no trae el estado** — el servicio llama `GET /v1/payments/{id}` para resolverlo.
- Firma `x-signature` con template `id:<data.id>;request-id:<x-req-id>;ts:<ts>;`.

```mermaid
sequenceDiagram
    autonumber
    actor U as Usuario
    participant F as Frontend
    participant B as Backend
    participant DB as PostgreSQL
    participant MP as Mercado Pago

    U->>F: Clic en Comprar
    F->>B: POST /api/orders (Idempotency-Key opcional)
    B->>DB: INSERT order status=PENDING
    B-->>F: 201 {orderId, status: PENDING}

    U->>F: Elige Mercado Pago
    F->>B: POST /api/orders/{id}/payments provider=MERCADOPAGO

    alt Primer intento
        B->>MP: POST /v1/orders<br/>X-Idempotency-Key: attemptId<br/>external_reference = orderId
        MP-->>B: {id: ORD..., checkout_url}
        B->>DB: INSERT payment (provider_reference_id = ORD...)<br/>order.status = AWAITING_PAYMENT
    else Segundo clic (double-click) sobre la misma orden
        B->>DB: Reutiliza Payment PENDING existente (no llama a MP)
    end

    B-->>F: 200 {paymentId, providerReferenceId, initUrl: checkout_url, status: PENDING}

    F->>U: Redirige a checkout de Mercado Pago
    U->>MP: Paga (tarjeta o PSE)
    MP-->>U: Redirige a success/failure/pending URL

    U->>F: Abre página de retorno
    loop Polling hasta estado final (fallback si webhook no llega)
        F->>B: GET /api/orders/{id}
        B-->>F: {status}
    end

    Note over MP,B: Asincronía — notificación server-to-server
    MP-)B: POST /webhooks/MERCADOPAGO<br/>x-signature, x-request-id<br/>body: {id, type:"payment", data:{id: paymentId}}

    B->>B: Valida HMAC-SHA256 timing-safe<br/>sobre template id;request-id;ts
    alt Firma inválida
        B-->>MP: 401 Unauthorized
    else Firma válida
        B->>DB: INSERT webhook_event (UNIQUE provider+event_id)
        alt Evento duplicado
            B-->>MP: 200 OK (ignorado)
        else Evento nuevo (status = null en el webhook)
            B->>MP: GET /v1/payments/{paymentId}
            MP-->>B: {status, external_reference, ...}
            B->>DB: payment.status + order.status<br/>APPROVED→PAID, REJECTED/CANCELLED→FAILED
            B-->>MP: 200 OK
        end
    end
```

Notas:

- El redirect del usuario **no** confirma el pago; solo lo hace el webhook (o la conciliación).
- Con PSE es normal que la orden quede en `AWAITING_PAYMENT` varios minutos.
- `X-Idempotency-Key` en el POST a MP evita cobros duplicados si el backend reintenta por timeout.
- **Dos columnas de id** en `payments`: `provider_reference_id` (el `ORD...` que devuelve MP al crear) y `external_payment_id` (el `paymentId` que llega por webhook).
- MP exige llamar `GET /v1/payments/{id}` porque **el webhook no contiene el nuevo estado** — solo dice "algo cambió para el pago X". Compárese con Bold (diagrama 06), que sí lo trae.
