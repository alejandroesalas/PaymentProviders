# 01. Crear orden y pagar con Mercado Pago

Aplica a tarjeta y a PSE. En PSE el pago suele quedar **pendiente** hasta que el banco confirma.

```mermaid
sequenceDiagram
    autonumber
    actor U as Usuario
    participant F as Frontend React
    participant B as Backend Spring Boot
    participant DB as PostgreSQL
    participant MP as Mercado Pago

    U->>F: Clic en Comprar
    F->>B: POST /api/orders
    B->>DB: Guarda orden en estado CREATED
    B-->>F: 201 orderId

    U->>F: Elige Mercado Pago o PSE
    F->>B: POST /api/orders/{id}/payments provider MERCADOPAGO
    B->>MP: Crea la order de pago con Idempotency Key
    MP-->>B: Datos del pago y URL de redireccion
    B->>DB: Guarda pago externo y orden en PENDING_PAYMENT
    B-->>F: redirectUrl

    F->>U: Redirige a Mercado Pago o al banco PSE
    U->>MP: Paga
    MP-->>U: Redirige al return URL del frontend

    U->>F: Abre pagina de resultado
    loop Cada pocos segundos hasta estado final
        F->>B: GET /api/orders/{id}
        B-->>F: Estado actual de la orden
    end

    Note over MP,B: En paralelo y de forma asincrona
    MP-)B: POST /webhooks/mercadopago
    Note over B: Ver diagrama 03 para validacion e idempotencia
    B->>DB: Orden pasa a PAID o REJECTED
```

Notas:

- El redirect de vuelta **no** confirma el pago. Solo lo hace el webhook (o la conciliación).
- Con PSE es normal ver la orden en `PENDING_PAYMENT` durante un tiempo.
- La `Idempotency Key` evita cobros duplicados si el backend reintenta la petición por un timeout.
