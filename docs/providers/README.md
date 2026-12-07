# Documentación de proveedores

Enlaces oficiales para consultar mientras se implementa. Revisar siempre la fecha de actualización de cada página: las pasarelas cambian sus APIs con frecuencia.

## Mercado Pago (Colombia)

Incluye tarjeta y PSE.

- Documentación general de pagos online: <https://www.mercadopago.com.co/developers/es/docs/online-payments>
- Checkout Pro vía Orders API (resumen): <https://www.mercadopago.com.co/developers/es/docs/checkout-pro-orders/overview>
- PSE con Checkout API (Orders): <https://www.mercadopago.com.co/developers/es/docs/checkout-api-orders/payment-integration/pse>
- Compra de prueba con PSE: <https://www.mercadopago.com.co/developers/es/docs/checkout-api-orders/integration-test/pse>
- Compras de prueba con Checkout Pro: <https://www.mercadopago.com.co/developers/es/docs/checkout-pro/integration-test/test-purchases>
- Webhooks (configuración, simulador y validación de `x-signature`): <https://www.mercadopago.com/developers/es/docs/your-integrations/notifications/webhooks>

Notas:

- Mercado Pago documenta dos vías para Checkout Pro: **Preferences API** y la nueva **Orders API**. Este proyecto usa Orders cuando sea posible.
- En pruebas se recomienda usar una pestaña de incógnito y las cuentas de prueba (vendedor y comprador).

## PayPal

- Webhooks (integración, eventos y verificación): <https://developer.paypal.com/api/rest/webhooks/rest>
- Endpoint de verificación de firma: <https://developer.paypal.com/api/webhooks/v1/verify-webhook-signature-post>
- Checkout estándar, primeros pasos: <https://developer.paypal.com/studio/checkout/standard/getstarted>
- Checkout estándar, integración: <https://developer.paypal.com/studio/checkout/standard/integrate>
- Integración con React (JS SDK v5): <https://developer.paypal.com/v5/checkout/one-time>
- Integración con JS SDK v6: <https://developer.paypal.com/checkout/integrate>

Notas:

- La versión 5 del JS SDK sigue soportada, pero PayPal recomienda la v6 para integraciones nuevas. Decidir cuál usar antes de implementar el frontend.
- Los eventos simulados (mock) desde el panel no pasan la verificación por postback. Para firmarlos se usa el ID literal `WEBHOOK_ID`.
- Hay dos formas de validar un webhook: verificar la firma uno mismo o delegarlo al endpoint de verificación de PayPal.

## PSE

PSE se usa a través de Mercado Pago en este proyecto, no directamente.

- Sitio oficial de PSE: <https://www.pse.com.co/>

## Alternativas opcionales (no verificadas aún)

- Wompi: <https://docs.wompi.co/>
- PayU Latam: <https://developers.payulatam.com/>

## Herramientas

Enlaces generales, pendientes de verificar al momento de usarlos.

- Spring Boot: <https://docs.spring.io/spring-boot/>
- Testcontainers (Java): <https://java.testcontainers.org/>
- WireMock: <https://wiremock.org/docs/>
- Flyway: <https://documentation.red-gate.com/flyway>
- ngrok: <https://ngrok.com/docs>
- Cloudflare Tunnel: <https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/>
- Mermaid: <https://mermaid.js.org/>
