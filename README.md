# payments-lab

Proyecto de práctica para integrar pasarelas de pago (**Mercado Pago**, **PayPal** y **PSE**) con un backend en **Java + Spring Boot** y un frontend sencillo en **React**.

> Todo corre en **modo sandbox**. No se procesa dinero real. Nunca subas llaves reales al repositorio.

## Objetivo

Practicar el ciclo completo de un pago online:

1. Crear una orden.
2. Pagarla en una pasarela (redirección o botón embebido).
3. Confirmarla de forma confiable mediante **webhooks**.
4. Recuperarse cuando algo falla (webhook duplicado, webhook que no llega, pago pendiente).

## Conceptos que se practican

| Concepto | Dónde se ve |
|---|---|
| Patrón Strategy / Adapter (`PaymentProvider`) | Una implementación por pasarela |
| Webhooks y validación de firmas | `parseWebhook` de cada proveedor |
| Idempotencia | Tabla de eventos con restricción `UNIQUE` y `Idempotency-Key` al crear pagos |
| Estados normalizados | Cada proveedor traduce sus estados a los nuestros |
| Conciliación (plan B) | Job programado que consulta pagos pendientes |
| Pruebas de integración | Testcontainers + WireMock |

## Arquitectura

```mermaid
flowchart LR
    U[Usuario] --> F[Frontend React]
    F -->|REST| B[Backend Spring Boot]
    B --> DB[(PostgreSQL)]
    B -->|crea pagos y consulta estado| MP[Mercado Pago]
    B -->|crea y captura ordenes| PP[PayPal]
    MP -.->|webhook| B
    PP -.->|webhook| B
    U -->|paga en| MP
    U -->|aprueba en| PP
```

Principios:

- Las llaves secretas viven **solo en el backend** (variables de entorno).
- El **webhook es la fuente de verdad**. El redirect de vuelta solo mejora la experiencia del usuario.
- El resto del sistema no conoce a ninguna pasarela: solo habla con la interfaz `PaymentProvider`.

## Proveedores

| Proveedor | Métodos | Modelo de integración |
|---|---|---|
| Mercado Pago | Tarjeta, PSE | Redirección / Orders API |
| PayPal | Cuenta PayPal, tarjeta | Botón (JS SDK) + crear y capturar orden |

PSE se integra a través de Mercado Pago, no de forma directa. Opcional más adelante: Wompi o PayU.

Enlaces a la documentación oficial: [docs/providers/README.md](docs/providers/README.md).

## Diagramas de secuencia

Ver [docs/diagrams/](docs/diagrams/README.md):

1. [Crear orden y pagar con Mercado Pago](docs/diagrams/01-mercadopago-flow.md)
2. [Crear orden y pagar con PayPal](docs/diagrams/02-paypal-flow.md)
3. [Procesamiento de webhooks (con validación e idempotencia)](docs/diagrams/03-webhook-processing.md)
4. [Conciliación de pagos pendientes](docs/diagrams/04-reconciliation-job.md)
5. [Máquina de estados de la orden](docs/diagrams/05-order-states.md)

## Contrato del backend (borrador)

```java
public interface PaymentProvider {
    String name();                                          // "MERCADOPAGO", "PAYPAL"
    PaymentInit createPayment(Order order);                 // URL o ID para el frontend
    PaymentStatus fetchStatus(String externalId);           // usado por el job de conciliación
    WebhookEvent parseWebhook(HttpHeaders h, String body);  // valida firma y normaliza
}
```

Endpoints previstos:

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/orders` | Crea una orden |
| GET | `/api/orders/{id}` | Consulta la orden y su estado |
| POST | `/api/orders/{id}/payments` | Inicia el pago con un proveedor |
| POST | `/webhooks/{provider}` | Recibe notificaciones de la pasarela |

## Stack

- Java 25 (LTS) y Spring Boot 4.1.x. Confirmar la última versión estable en [start.spring.io](https://start.spring.io).
- PostgreSQL + Flyway.
- Docker Compose.
- Pruebas: JUnit 5, Testcontainers, WireMock.
- Frontend: React + Vite.
- Túnel para webhooks en local: ngrok o Cloudflare Tunnel.

## Estructura prevista

```text
payments-lab/
├── README.md
├── docs/
│   ├── diagrams/        # diagramas de secuencia (Mermaid)
│   └── providers/       # enlaces a la documentación de cada proveedor
├── backend/             # Spring Boot (pendiente)
├── frontend/            # React (pendiente)
├── docker-compose.yml   # pendiente
└── .env.example
```

## Escenarios de prueba objetivo

- [ ] Pago aprobado.
- [ ] Pago rechazado.
- [ ] Pago pendiente que se aprueba después (típico de PSE).
- [ ] Webhook duplicado (no debe duplicar efectos).
- [ ] Webhook con firma inválida (debe rechazarse).
- [ ] Webhook que nunca llega (lo recupera el job de conciliación).
- [ ] Orden pendiente que expira.

## Hoja de ruta

1. [x] Documentación y diagramas.
2. [ ] Esqueleto del backend, base de datos y migraciones.
3. [ ] Integración con Mercado Pago (tarjeta y PSE).
4. [ ] Integración con PayPal.
5. [ ] Webhooks, firmas e idempotencia.
6. [ ] Job de conciliación y expiración de órdenes.
7. [ ] Frontend React: checkout, resultado y lista de órdenes.
8. [ ] Panel de depuración con los webhooks recibidos.
9. [ ] Pruebas de integración.
10. [ ] Despliegue de demo (por ejemplo en Railway).

## Mejoras productivas futuras (post-MVP)

Piezas que un sistema de pagos "de verdad" tiene y que nuestro modelo simple no cubre.
No se abordan en los primeros PRs — notas para no perderlas de vista:

- [ ] **`PaymentIntent` entre `Order` y `Payment`.** Agrupa reintentos bajo una "intención de pago"
      concreta (ej. "pagar con MP"), permite retries automáticos coordinados. Modelo estilo Stripe.
- [ ] **Tabla `payment_events` / state log.** Fila por cada transición (`created`, `redirected`,
      `webhook_received`, `status_changed`). Oro para debugging de incidentes y auditoría.
- [ ] **Outbox pattern para side-effects.** El `UPDATE order SET status=PAID` y el "mandar email de
      confirmación" no deben vivir en la misma transacción. Publicar evento `OrderPaid` a una tabla
      outbox + worker consumer (o Kafka/RabbitMQ).
- [ ] **Refunds / disputes / chargebacks.** Tablas propias (`refunds`, `disputes`) enlazadas al
      `payment_id`, con su propio ciclo de vida y webhooks (`chargeback.created`, etc).
- [ ] **Separación auth vs capture.** Autorizar la tarjeta ahora, capturar después (patrón común
      en marketplaces y suscripciones).
- [ ] **Correlation ID / tracing distribuido.** ID único que viaja desde el request del frontend
      hasta el webhook, pegado a cada log line.
- [ ] **Métricas por provider.** Tasa de aprobación, latencia media del webhook, % órdenes
      expiradas — para dashboards y alertas.

## Seguridad

- Usar únicamente credenciales **sandbox**.
- Guardar llaves en variables de entorno. Copiar `.env.example` a `.env` (ignorado por git).
- Validar la firma de cada webhook antes de procesarlo.
