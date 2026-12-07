# 05. Máquina de estados de la orden

Estados propios del sistema. Cada `PaymentProvider` traduce los estados de su pasarela a estos.

```mermaid
stateDiagram-v2
    [*] --> CREATED: POST /api/orders
    CREATED --> PENDING_PAYMENT: Se inicia el pago
    CREATED --> CANCELLED: El usuario cancela

    PENDING_PAYMENT --> PAID: Webhook o conciliacion aprobados
    PENDING_PAYMENT --> REJECTED: Webhook o conciliacion rechazados
    PENDING_PAYMENT --> EXPIRED: Vence el tiempo limite
    PENDING_PAYMENT --> CANCELLED: El usuario cancela

    REJECTED --> PENDING_PAYMENT: Reintento de pago
    PAID --> REFUNDED: Reembolso opcional

    PAID --> [*]
    EXPIRED --> [*]
    CANCELLED --> [*]
    REFUNDED --> [*]
```

Traducción de estados (ejemplo, a completar con la documentación de cada proveedor):

| Estado propio | Mercado Pago | PayPal |
|---|---|---|
| `PAID` | aprobado | `COMPLETED` |
| `REJECTED` | rechazado | `DECLINED` o `DENIED` |
| `PENDING_PAYMENT` | pendiente o en proceso | `CREATED`, `APPROVED` o `PENDING` |

Los nombres exactos de estado deben verificarse en la documentación oficial antes de implementarlos.
