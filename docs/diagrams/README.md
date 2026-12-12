# Diagramas

Los diagramas están escritos en [Mermaid](https://mermaid.js.org/), que GitHub renderiza directamente en los archivos `.md`.

| # | Diagrama | Qué muestra |
|---|---|---|
| 01 | [Mercado Pago](01-mercadopago-flow.md) | Crear orden, pagar por redirección (tarjeta y PSE) y confirmar |
| 02 | [PayPal](02-paypal-flow.md) | Botón del JS SDK, crear orden, aprobar y capturar |
| 03 | [Webhooks](03-webhook-processing.md) | Validación de firma, idempotencia y respuesta rápida |
| 04 | [Conciliación](04-reconciliation-job.md) | Job que consulta pagos pendientes cuando el webhook no llega |
| 05 | [Estados](05-order-states.md) | Estados de la orden y transiciones permitidas |
| 06 | [Bold](06-bold-flow.md) | Payment Links, webhook con status embebido, firma base64-then-HMAC |
| 07 | [Wompi](07-wompi-flow.md) | Web Checkout URL-firmada (sin POST al crear), webhook con firma en body |

Los nombres de endpoints de las pasarelas y los campos exactos deben contrastarse con la documentación oficial enlazada en [../providers/README.md](../providers/README.md).
