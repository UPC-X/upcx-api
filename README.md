# UPC-X API

Spring Boot 4.1.1 · Java 21 · PostgreSQL 17 · Flyway · Spring JDBC.

Primer recorrido funcional: cuenta institucional verificada, contraseña y recuperación, avisos con foto, conversaciones, acuerdo de encuentro, reserva exclusiva, cierre bilateral y reseña. Las mismas operaciones sirven a Angular y Flutter.

## Ejecutar localmente

```bash
docker compose up -d db mailpit
COOKIE_SECURE=false ./mvnw spring-boot:run
```

API: http://localhost:8080 · salud: `/actuator/health` · Mailpit: http://localhost:8025.
PostgreSQL escucha en `127.0.0.1:55432`; usuario/base `upcx`, contraseña de desarrollo en `.env.example`. No afecta un PostgreSQL existente en 5432. El archivo `.env` es leído por Compose; al ejecutar Java directamente, exportar las variables necesarias en la shell.

Alternativa completamente en Docker: `docker compose --profile app up --build -d`. Los datos y fotos persisten en volúmenes. `docker compose down` conserva esos volúmenes.

## Verificar

```bash
./mvnw verify
python3 scripts/smoke.py
```

La segunda orden necesita API y Mailpit encendidos; crea cuentas **sintéticas** y avisos en la base local. Comprueba OTP, sesiones web/móvil, permisos, fotos, conversación, cierre bilateral, reseñas, reserva concurrente, cancelación, CSRF, recuperación y salida. No usar contra producción.

Contrato: [OpenAPI](docs/openapi.json). Importar en Bruno, o abrir la colección `bruno/`. Las muestras no contienen credenciales reales.

## Seguridad y decisiones

- Solo dominio exacto `@upc.edu.pe`; contraseñas BCrypt, códigos de seis dígitos con hash BCrypt, diez minutos y cinco intentos. Reenvío: un minuto. Limitación adicional por IP/ruta de acceso: 30 solicitudes/minuto, en memoria para una instancia.
- Sesión opaca de 256 bits; solo su hash se guarda en PostgreSQL y vence a las 12 horas. Recuperar contraseña revoca todas las sesiones.
- Web: cookie `HttpOnly`, `SameSite=Lax`, `Secure` por defecto; solo en localhost usar `COOKIE_SECURE=false`. Móvil: bearer token, guardado por el cliente en almacenamiento seguro.
- Toda mutación exige `X-UPCX-Client: web` o `mobile`; CORS solo admite `WEB_ORIGIN`. El navegador no recibe tokens en JSON. La API valida identidad y participantes en cada operación.
- Reservar bloquea la fila del aviso dentro de una transacción; las aceptaciones no equivalen a confirmaciones de entrega. Cada participante solo confirma por sí mismo. La reseña requiere cierre bilateral y es única por participante.
- Fotos JPEG/PNG hasta 5 MB y 20 megapíxeles, recodificadas como PNG sin metadatos. Se sirven por UUID. Guardadas en disco local/volumen durante esta entrega.
- Spring JDBC simplifica las operaciones y los bloqueos explícitos de este primer incremento. Flyway es la fuente del esquema; se registró esta elección frente a la mención anterior de JPA.

## Despliegue pendiente

Destino elegido: Render + Neon, fotos en R2 y correo Resend. Esta entrega funciona localmente; todavía **no integra R2 ni Resend**. El almacenamiento local exige disco persistente al desplegar; no sirve por sí solo en el disco efímero de Render. Mantener el servicio privado/local hasta configurar esos proveedores y su dominio.

Para correo SMTP externo, usar `MAIL_HOST`, `MAIL_PORT`, `MAIL_USER`, `MAIL_PASSWORD`, `MAIL_AUTH=true`, `MAIL_TLS=true` y `MAIL_FROM` verificado. La integración específica con la API de Resend queda pendiente. Configurar `DB_URL` con TLS para Neon, credenciales de entorno, `WEB_ORIGIN` exacto y cookie segura.

Alcance pendiente: edición/retirada de avisos, ofertas continuas/servicios, favoritos, evidencia opcional de pago, perfiles públicos completos, soporte/reportes, i18n y el resto del backlog. La conversación registra mensajes mediante refresco periódico; no usa WebSocket. Una conversación permite un único acuerdo, incluso después de cancelarlo, conforme al modelo inicial.

## Estado de publicación

El código y los workflows están publicados en `main` y `develop`. Las comprobaciones de GitHub Actions pasaron antes de integrar los PR #1 y #2. Consultar [Actions](https://github.com/UPC-X/upcx-api/actions) para verificar cada revisión. La [guía de revisión y pruebas](https://github.com/UPC-X/report-UPC/blob/feature/chapter5/docs/review-and-test.md) explica cómo iniciar el entorno, probar web y Samsung y continuar el desarrollo.

El plan actual de la organización no permite proteger estas ramas privadas: se aplica manualmente el procedimiento de PR y pruebas satisfactorias antes de integrar. La validación de la interfaz en el Samsung físico sigue pendiente.
