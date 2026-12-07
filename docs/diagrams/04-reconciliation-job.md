# 04. Conciliación de pagos pendientes

Plan B cuando un webhook no llega o se pierde. Un job programado consulta a la pasarela el estado de los pagos que llevan demasiado tiempo pendientes.

```mermaid
sequenceDiagram
    autonumber
    participant J as Job programado
    participant S as PaymentService
    participant DB as PostgreSQL
    participant P as PaymentProvider
    participant G as Pasarela

    loop Cada N minutos
        J->>S: reconcilePending()
        S->>DB: Busca pagos PENDING con mas de X minutos
        DB-->>S: Lista de pagos

        loop Por cada pago
            S->>P: fetchStatus(externalId)
            P->>G: Consulta el pago
            G-->>P: Estado actual
            P-->>S: Estado normalizado

            alt Estado final PAID o REJECTED
                S->>DB: Aplica la transicion con las mismas reglas del webhook
            else Sigue pendiente
                Note over S: No hace nada y reintenta en la proxima vuelta
            end
        end
    end

    J->>S: expireOldOrders()
    S->>DB: Marca EXPIRED las ordenes pendientes mas alla del limite
```

Reglas:

- Reutilizar exactamente la misma lógica de transición que el webhook, para no tener dos caminos distintos.
- Una orden ya `PAID` nunca vuelve a otro estado por conciliación.
