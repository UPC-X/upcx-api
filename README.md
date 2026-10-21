# UPC-X API

Spring Boot 4.1.1 · Java 21 · PostgreSQL 17 · Flyway · Spring JDBC.

API compartida por la web en Vue 3 y por Flutter: cuenta institucional, productos, favoritos, conversaciones, acuerdos, comprobantes privados y reputación. Conserva `/api`, entradas camelCase, respuestas snake_case y arrays sin envoltorios.

## Desarrollo local

```bash
docker compose up -d db mailpit
COOKIE_SECURE=false ./mvnw spring-boot:run
```

En PowerShell, seleccionar Java 21 mediante `JAVA_HOME`, establecer `$env:COOKIE_SECURE='false'` y ejecutar `.\mvnw.cmd spring-boot:run`.

API: `http://localhost:8080`; Mailpit: `http://localhost:8025`. PostgreSQL usa el puerto estándar **5432** en el host, dentro de Docker, en Java y en CI. Compose publica `127.0.0.1:5432:5432`; Java local usa `jdbc:postgresql://localhost:5432/upcx` y la API en Docker usa `jdbc:postgresql://db:5432/upcx`. Usuario y base locales: `upcx`. `.env` es leído por Compose; exportar las variables al ejecutar Java directamente.

Alternativa Docker completa: `docker compose --profile app up --build -d`. Los datos y las fotos locales persisten en volúmenes; `docker compose down` los conserva.

## Contrato y operaciones

[OpenAPI](docs/openapi.json) incluye cuerpos, respuestas, errores y autenticación. Colección local: `bruno/`.

- Registro, OTP, recuperación y sesión: `/api/auth/*`.
- Catálogo, detalle y publicación: `/api/listings`, `/api/listings/{id}`.
- Mis publicaciones: `/api/me/listings`. `PUT /api/listings/{id}` edita; `DELETE` retira sin borrar historial. Solo el dueño modifica un aviso disponible sin acuerdos abiertos.
- Favoritos: `GET /api/me/favorites`, `PUT` y `DELETE /api/me/favorites/{id}`; modificaciones idempotentes.
- Perfil y reputación: `GET /api/students/{id}`, sin correo ni detalles privados de acuerdos. La reputación cuenta la reseña más reciente de cada autor, para que las compras repetidas no inflen el promedio; `no_show_declarations` suma las inasistencias que otros declararon.
- Conversaciones, mensajes y acuerdos: `/api/conversations/*`. Bandeja por última actividad. `limit` (1–100) y `offset` permiten paginar catálogo, publicaciones propias, favoritos, bandeja y reseñas del perfil. El detalle trae el acuerdo actual (`deal`) y todos los de la conversación (`deal_history`), cada uno con sus pasos (`events`) y reseñas.
- Pasos del acuerdo: `POST`/`PUT …/deal`, `…/deal/accept`, `/confirm`, `/cancel` (motivo opcional) y `/no-show`. Cada paso puede nombrar su acuerdo con `dealId`; sin él solo procede si la conversación tiene uno. Al aceptar, `revision` evita aceptar condiciones reprogramadas que la pantalla no mostraba. Reseñas por acuerdo (`dealId`), con comentario opcional.
- Comprobantes: `GET/POST /api/conversations/{id}/payment-evidences`; multipart `file` más `method`, `amount`, `reference`, `dealId` y `replacesId` opcionales, durante un acuerdo aceptado. La contraparte responde una vez con `POST /api/payment-evidences/{id}/received` o `/disputed` (nota opcional); una corrección es un comprobante nuevo con `replacesId` y conserva el anterior. Imagen: `/api/payment-evidences/{id}/image`, solo para participantes, incluso tras cierre o cancelación.
- Notificaciones privadas: `GET /api/me/notifications` con `limit`, `offset` y `unread=true` opcional. Los avisos de acuerdos, comprobantes y reseñas se guardan en la misma transacción que su actividad. `POST /api/me/notifications/read` acepta `ids` opcionales; sin ellos marca todas las propias y una lista vacía no cambia nada. `GET /api/me/summary` cuenta exactamente mensajes, conversaciones y notificaciones no leídos.
- Polling incremental: `GET /api/conversations/{id}/messages?after=UUID&limit=100` devuelve mensajes posteriores al cursor en orden estable. `include_messages=false` en el detalle permite refrescar los acuerdos sin volver a descargar mensajes. `POST …/messages` admite `clientId` UUID: un reintento con el mismo texto no duplica el envío; reutilizarlo con otro contenido responde 409.
- Páginas y filtros: `X-Total-Count` en catálogo, publicaciones propias, favoritos, conversaciones y notificaciones. Catálogo por `seller_id`, publicaciones propias por `status`, conversaciones por `listing_id` y `unread=true`. Los avisos incluyen `is_favorite` del usuario actual; el perfil público incluye `active_listings_count` (disponibles y reservados).

Web: cookie host-only `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/api` y `credentials: include`. Móvil: bearer en almacenamiento seguro. Las mutaciones exigen `X-UPCX-Client: web` o `mobile`. CORS admite únicamente los orígenes exactos de `WEB_ORIGIN` (separados por comas; en local, `http://127.0.0.1:4200` y `http://localhost:4200`).

Solo correos del dominio exacto `@upc.edu.pe`. Contraseñas y OTP usan BCrypt. Código de diez minutos y cinco intentos; reenvío con un minuto de espera. Sesiones opacas de doce horas; recuperar contraseña revoca todas. Las transiciones de identidad serializan cambios por estudiante.

Fotos JPEG/PNG hasta 5 MB y 20 megapíxeles, recodificadas sin metadatos. Fotos de producto públicas; comprobantes privados que no pueden publicarse como fotos de producto. Un comprobante no certifica el pago.

Reserva exclusiva y cierre bilateral transaccionales. Una sola confirmación no completa la entrega ni habilita reseñas. A lo sumo un acuerdo abierto por conversación: tras una cancelación o una inasistencia se puede proponer otro en el mismo chat, hasta tres no concretados (`upcx.deals.max-unsuccessful`). La inasistencia se declara desde 15 minutos después del encuentro (`upcx.deals.no-show-wait`), sin confirmaciones de entrega, y libera la reserva. Una oferta continua nunca se reserva ni se vende: el mismo comprador puede coordinar otra compra tras completar la anterior. Mensajería por polling.

## Arquitectura

Monolito modular con los contextos del informe. Cada paquete `pe.edu.upc.upcx.<contexto>` separa `domain` (agregados, value objects, comandos y consultas), `application` (servicios de comandos y de consultas), `infrastructure` (repositorios `JdbcClient`, correo y almacenamiento) e `interfaces` (REST y fachadas `acl` para los demás contextos).

| Contexto | Componente C4 | Rutas |
|---|---|---|
| `shared` | Entrada y seguridad | Cabecera de cliente, límite de intentos, CORS, errores, mensajes y `/api/openapi.json` |
| `iam` | Identidad y perfil · adaptador de correo | `/api/auth/*`, `PUT /api/me/profile` |
| `media` | Adaptador de medios | `/api/images` |
| `marketplace` | Catálogo y disponibilidad | `/api/listings`, `/api/meta`, `/api/me/listings`, `/api/me/favorites` |
| `communication` | Conversaciones y mensajes | `POST /api/listings/{id}/contact`, `/api/conversations` y sus mensajes |
| `transactions` | Acuerdos y reputación | `…/deal`, `…/reviews`, `…/payment-evidences`, `/api/students/{id}`, `/api/me/history` |

Las dependencias bajan en ese orden y solo cruzan fachadas `acl`. Para no formar ciclos, `marketplace` y `communication` declaran los puertos `ListingCoordinations` y `ConversationDeals`, que `transactions` implementa. Se conserva el orden de bloqueo aviso → acuerdo → comprobante. Las escrituras pasan por agregados con reglas (`Listing`, `Deal`, `Challenge`); las lecturas son consultas SQL que devuelven el contrato tal cual. El perfil público y el historial viven en `transactions` porque se calculan desde acuerdos y reseñas.

Los mensajes se resuelven por clave: `messages.properties` (inglés) y `messages_es.properties`. Mientras web y móvil no envíen `Accept-Language`, la API responde siempre en es-419 (`spring.web.locale-resolver=fixed`). Los errores responden `{message, code}`: `code` es la clave del mensaje y no cambia con el idioma, así que los clientes deciden con ella.

## Verificar

```bash
./mvnw verify
python3 scripts/smoke.py
python3 scripts/smoke_mvp.py
```

Maven necesita PostgreSQL. Los recorridos HTTP necesitan API y Mailpit; crean datos sintéticos en una base local/CI descartable. No ejecutarlos contra el despliegue compartido ni producción. CI verifica los cambios antes de promoverlos.

`verify` incluye pruebas unitarias de los agregados (sin Spring ni base de datos) y los criterios de aceptación de las historias como escenarios Cucumber en `src/test/resources/features`, con etiquetas `@USxx`. Los escenarios recorren la API real con su cadena de seguridad sobre PostgreSQL; el reporte queda en `target/cucumber/acceptance.html`.

## Render Free + Neon + R2 + Resend

`render.yaml` prepara Docker, región Ohio junto a Neon, `api.upcx.tech`, perfil `production`, salud de proceso y despliegue tras CI. Crear el servicio mediante Blueprint y conectar el repositorio privado. `WEB_ORIGIN=https://app.upcx.tech`: publicar la web bajo ese mismo sitio para conservar la cookie.

Configurar secretos de Render:

| Variable | Valor |
|---|---|
| `DB_URL` | JDBC directo de Neon con TLS: `jdbc:postgresql://HOST:5432/neondb?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&channelBinding=require`; elegir el hostname sin `-pooler` para Flyway. Hikari limita las conexiones de la API. |
| `DB_USER`, `DB_PASSWORD` | Credenciales Neon |
| `R2_ENDPOINT` | Endpoint S3 HTTPS de R2 |
| `R2_BUCKET` | `upcx-media`, privado |
| `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | Clave S3 limitada al bucket |
| `RESEND_API_KEY` | Clave de envío del dominio verificado |
| `MAIL_FROM` | `no-reply@notifications.upcx.tech` |

`production` exige base de datos, cookies seguras, R2 y Resend, y conserva archivos fuera del disco efímero. Local: `MEDIA_STORAGE=local` y `MAIL_PROVIDER=smtp` para volumen de fotos y Mailpit.

En Namify/.TECH añadir CNAME `api` al destino de Render y los registros exactos de Resend para `notifications.upcx.tech`. Esperar verificación DNS/TLS antes de la entrega. Configurar credenciales como secretos, fuera de Git.

Render Free se suspende por inactividad. Salud: `/actuator/health/liveness`, sin consulta a la base; `/actuator/health/readiness` comprueba la base bajo demanda. Pool de hasta cinco conexiones que cierra las inactivas. Mantenerse dentro de las cuotas de proveedores.

Para conservar fotos locales existentes al cambiar a R2, copiarlas previamente al bucket con sus claves UUID. Las migraciones conservan referencias, pero no trasladan archivos.

Antes de promover V8 y V9 (contrato 0.4.0), crear una rama o un respaldo de Neon y ensayar su restauración: el rollback de Render reutiliza un artefacto anterior, pero no revierte migraciones. Web y móvil del mismo corte se promueven junto con la API.

Siguiente incremento: reportes y soporte, e inglés por defecto cuando web y móvil envíen `Accept-Language`.
