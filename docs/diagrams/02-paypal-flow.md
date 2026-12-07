# 02. Crear orden y pagar con PayPal

PayPal usa un botón del JavaScript SDK en el navegador. El backend crea la orden en PayPal y luego la **captura** cuando el usuario la aprueba.

```mermaid
sequenceDiagram
    autonumber
    actor U as Usuario
    participant F as Frontend React
    participant B as Backend Spring Boot
    participant DB as PostgreSQL
    participant PP as PayPal

    U->>F: Clic en Comprar
    F->>B: POST /api/orders
    B->>DB: Guarda orden en estado CREATED
    B-->>F: 201 orderId

    F->>U: Muestra el boton de PayPal
    U->>F: Clic en el boton
    Note over F: callback createOrder del JS SDK
    F->>B: POST /api/orders/{id}/payments provider PAYPAL
    B->>PP: POST /v2/checkout/orders
    PP-->>B: paypalOrderId
    B->>DB: Guarda pago externo y orden en PENDING_PAYMENT
    B-->>F: paypalOrderId

    F->>U: Abre ventana de PayPal
    U->>PP: Inicia sesion y aprueba
    PP-->>F: callback onApprove con paypalOrderId

    F->>B: POST /api/orders/{id}/payments/capture
    B->>PP: POST /v2/checkout/orders/{paypalOrderId}/capture
    PP-->>B: Resultado de la captura
    B->>DB: Actualiza estado segun la respuesta
    B-->>F: Estado de la orden

    Note over PP,B: En paralelo y de forma asincrona
    PP-)B: POST /webhooks/paypal con PAYMENT.CAPTURE.COMPLETED
    Note over B: Verifica firma, aplica idempotencia y confirma el estado final
    B->>DB: Orden pasa a PAID
```

Notas:

- Capturar desde el frontend no basta como confirmación final: el webhook y la conciliación siguen siendo la fuente de verdad.
- Si el usuario cierra la ventana antes de `onApprove`, la orden queda `PENDING_PAYMENT` y la recoge el job de expiración.
