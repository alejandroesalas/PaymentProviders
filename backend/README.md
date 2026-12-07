# paymentlab-backend

Backend del lab de integración con pasarelas de pago.

## Stack

- Java 25
- Spring Boot 4.1 (virtual threads activados)
- PostgreSQL 17 + Flyway
- `RestClient` para llamar a las pasarelas
- JPA/Hibernate con `ddl-auto: validate` (Flyway manda sobre el esquema)

## Arrancar en local

1. **Copia** `.env.example` → `.env` en la raíz del repo y completa valores sandbox.

2. **Levanta Postgres + pgAdmin:**
   ```powershell
   cd D:\Personal\PaymentProviders
   docker compose up -d
   ```
   - Postgres: `localhost:5432`
   - pgAdmin UI: http://localhost:5050 (usuario/pass del `.env`)

3. **Corre el backend:**
   ```powershell
   cd backend
   mvn spring-boot:run
   ```
   Flyway aplica las 4 migraciones al arrancar. Hibernate valida que las entidades concuerden.

   App en: http://localhost:8080
   Health: http://localhost:8080/actuator/health

## Endpoints disponibles

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/orders` | Crea una orden (acepta header opcional `Idempotency-Key`) |
| GET | `/api/orders/{id}` | Consulta una orden |
| POST | `/api/orders/{id}/payments` | Inicia un pago con un provider. Body: `{"provider":"MERCADOPAGO"}` |
| POST | `/webhooks/{provider}` | Recibe notificación de la pasarela |

> Nota: los endpoints de `payments` y `webhooks` requieren una implementación de
> `PaymentProvider` registrada. Hoy el registry está vacío, así que devolverán
> 400 hasta que agreguemos MercadoPago / PayPal.

## Estructura

```
backend/src/main/java/com/aesalas/paymentlab/
├── config/         # RestClient + configuración
├── domain/         # Entidades JPA + enums (OrderStatus, PaymentStatus, ProviderType)
├── repository/     # Spring Data repositories
├── provider/       # Interfaz PaymentProvider + registry + records
├── service/        # OrderService, PaymentService, WebhookService
└── web/            # Controllers + DTOs + GlobalExceptionHandler
```

## MercadoPago (Checkout Pro — Orders API)

Implementado contra la **nueva Orders API** (`POST /v1/orders`), que reemplaza a Preferences (deprecada).

Flujo:

1. `POST /api/orders/{id}/payments` con `{"provider": "MERCADOPAGO"}`.
2. Backend llama `POST https://api.mercadopago.com/v1/orders` con:
   - Header `X-Idempotency-Key: <payment.id UUID>` (obligatorio en Orders).
   - Body: `type:"online"`, `processing_mode:"manual"`, `total_amount` (string), `external_reference = order.id`, `payer.email`, `items`, `config.online.{success_url, failure_url, pending_url, auto_return}`.
3. Backend guarda `Payment` con `provider_reference_id = order.id de MP` y `status = PENDING`.
4. Response incluye `checkout_url` → frontend redirige (sandbox vs prod depende del access_token, ya no hay `sandbox_init_point`).
5. Usuario paga en MP; MP envía webhook a `POST /webhooks/MERCADOPAGO` con headers `x-signature` + `x-request-id`.
6. `MercadoPagoSignatureValidator` valida HMAC-SHA256 del template `id:<data.id>;request-id:<req-id>;ts:<ts>;` con `mercadopago.webhook-secret`.
7. Webhook deduplica por `(provider, event_id)` en `webhook_events`.
8. `WebhookService` llama `GET /v1/payments/{data.id}` para obtener status autoritativo + `external_reference` (nuestro `order.id`).
9. Actualiza `payments.external_payment_id` + `status`, y `orders.status` según mapeo.

> **TODO**: la lógica de `parseWebhook` / `fetchDetails` está sujeta a confirmación con la
> doc oficial del webhook de Orders API (eventos `order.*` vs `payment.*`). Ver TODOs en
> `MercadoPagoProvider`.

### Variables requeridas en `.env`

```
MERCADOPAGO_ACCESS_TOKEN=TEST-xxxxxxxxxxxxxxxxx
MERCADOPAGO_WEBHOOK_SECRET=xxxxxxxxxxxxxxxxx
MERCADOPAGO_PAYER_EMAIL=test_user@testuser.com   # opcional, placeholder
APP_PUBLIC_URL=https://tu-tunel.ngrok.io          # para success/failure/pending_url
```

### Cómo obtener las credenciales y configurar webhooks

1. https://www.mercadopago.com.co/developers/panel/app → tu app "payments-lab" → **Credenciales de prueba** → copia `Access Token` (empieza con `TEST-`).
2. **IMPORTANTE (cambio vs Preferences)**: en Orders API el `notification_url` **NO** va en el body de la orden. Se configura **globalmente** en el DevPanel:
   - Menú **Webhooks** de tu app → agregar URL `https://tu-tunel.ngrok.io/webhooks/MERCADOPAGO`.
   - Generar clave secreta → copia como `MERCADOPAGO_WEBHOOK_SECRET`.
3. Exponer el backend al público: `ngrok http 8080` y usar la URL `https://xxxx.ngrok.io` como `APP_PUBLIC_URL`.
4. Si el ngrok cambia entre runs, hay que actualizar la URL en el DevPanel cada vez.

## Tests

```powershell
mvn test
```

Requiere Docker/Podman corriendo (Testcontainers levanta Postgres 17 para el test de integración).

- `MercadoPagoSignatureValidatorTest` — unit, HMAC verificado contra template conocido.
- `MercadoPagoProviderTest` — unit + WireMock, stubbea las dos APIs de MP.
- `MercadoPagoFlowIntegrationTest` — `@SpringBootTest` + Testcontainers + WireMock, flujo E2E: crear orden → iniciar pago → webhook aprobado → BD en `PAID`.

## Agregar un provider nuevo

1. Agregar el valor al enum `ProviderType`.
2. Implementar `PaymentProvider` como `@Component` (Spring lo registra solo en el `PaymentProviderRegistry`).
3. Levantar la app — el nuevo provider ya está disponible en `/api/orders/{id}/payments` y `/webhooks/{provider}`.

## Virtual threads

Activados en `application.yml` (`spring.threads.virtual.enabled: true`). Tomcat
usa virtual threads para manejar requests; con esto escalamos a miles de
conexiones concurrentes sin crecer el thread pool. Por eso Hikari está en
`maximum-pool-size: 30` (la DB se vuelve el cuello real, no los threads).
