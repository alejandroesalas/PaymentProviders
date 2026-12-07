# 03. Procesamiento de webhooks

El webhook es un endpoint **nuestro** que la pasarela llama cuando algo cambia. Debe validar la firma, ser idempotente y responder rápido.

```mermaid
sequenceDiagram
    autonumber
    participant G as Pasarela
    participant C as WebhookController
    participant P as PaymentProvider
    participant S as PaymentService
    participant DB as PostgreSQL

    G->>C: POST /webhooks/{provider} con headers y body
    C->>P: parseWebhook(headers, body)

    alt Firma invalida
        P-->>C: Excepcion
        C-->>G: 401 Unauthorized
    else Firma valida
        opt Confirmar con la API de la pasarela
            P->>G: Consulta el pago por su ID
            G-->>P: Estado real
        end
        P-->>C: WebhookEvent normalizado
        C->>S: process(event)

        S->>DB: INSERT en payment_events con eventId UNIQUE
        alt El eventId ya existia
            DB-->>S: Violacion de unicidad
            Note over S: Evento duplicado, se ignora
        else Evento nuevo
            S->>DB: Lee la orden y valida que la transicion de estado sea permitida
            S->>DB: Actualiza estado de orden y pago
        end

        C-->>G: 200 OK
    end
```

Reglas:

- Responder `200` rápido. Si la pasarela no recibe confirmación, **reintenta**.
- La inserción del evento y el cambio de estado van en **una sola transacción**.
- Un evento duplicado se ignora pero se responde `200` para que la pasarela deje de reintentar.
- Cada proveedor firma distinto, por eso la validación vive dentro de su implementación de `PaymentProvider`.
