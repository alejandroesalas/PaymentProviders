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

## Agregar un provider nuevo

1. Agregar el valor al enum `ProviderType`.
2. Implementar `PaymentProvider` como `@Component` (Spring lo registra solo en el `PaymentProviderRegistry`).
3. Levantar la app — el nuevo provider ya está disponible en `/api/orders/{id}/payments` y `/webhooks/{provider}`.

## Virtual threads

Activados en `application.yml` (`spring.threads.virtual.enabled: true`). Tomcat
usa virtual threads para manejar requests; con esto escalamos a miles de
conexiones concurrentes sin crecer el thread pool. Por eso Hikari está en
`maximum-pool-size: 30` (la DB se vuelve el cuello real, no los threads).
