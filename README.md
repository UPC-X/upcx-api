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

[OpenAPI 0.13.0](docs/openapi.json) incluye 64 operaciones con cuerpos, respuestas, errores y autenticación, descritas en inglés. `/api/docs` muestra el mismo contrato en el navegador, solo para lectura. Colección local: `bruno/`, con una petición por operación agrupada por flujo; sus scripts encadenan token, aviso, conversación y acuerdo. Usarla solo con el entorno `Local`.

- Registro, OTP, recuperación y sesión: `/api/auth/*`.
- Catálogo, detalle y publicación: `/api/listings`, `/api/listings/{id}`.
- Cada aviso incluye `seller_rating`, `seller_review_count` y `seller_sales_count`, también al publicar y en publicaciones propias y favoritos. El promedio usa la última reseña de cada autor, igual que el perfil público; las ventas cuentan todos los acuerdos completados como vendedor. Sin historial los valores son cero. Las consultas se agrupan por página.
- Mis publicaciones: `/api/me/listings`. `PUT /api/listings/{id}` edita; `DELETE` retira sin borrar historial. Solo el dueño modifica un aviso disponible sin acuerdos abiertos.
- Favoritos: `GET /api/me/favorites`, `PUT` y `DELETE /api/me/favorites/{id}`; modificaciones idempotentes.
- Perfil y reputación: `GET /api/students/{id}`, sin correo ni detalles privados de acuerdos. La reputación cuenta la reseña más reciente de cada autor, para que las compras repetidas no inflen el promedio; `no_show_declarations` suma las inasistencias que otros declararon.
- Conversaciones, mensajes y acuerdos: `/api/conversations/*`. Bandeja por última actividad. `limit` (1–100) y `offset` permiten paginar catálogo, publicaciones propias, favoritos, bandeja y reseñas del perfil. El detalle trae el acuerdo actual (`deal`) y todos los de la conversación (`deal_history`), cada uno con sus pasos (`events`) y reseñas.
- Pasos del acuerdo: `POST`/`PUT …/deal`, `…/deal/accept`, `/confirm`, `/cancel` (motivo opcional) y `/no-show`. Cada paso puede nombrar su acuerdo con `dealId`; sin él solo procede si la conversación tiene uno. Al aceptar, `revision` evita aceptar condiciones reprogramadas que la pantalla no mostraba. Reseñas por acuerdo (`dealId`), con comentario opcional.
- Comprobantes: `GET/POST /api/conversations/{id}/payment-evidences`; multipart `file` más `method`, `amount`, `reference`, `dealId` y `replacesId` opcionales, durante un acuerdo aceptado. La contraparte responde una vez con `POST /api/payment-evidences/{id}/received` o `/disputed` (nota opcional); una corrección es un comprobante nuevo con `replacesId` y conserva el anterior. Imagen: `/api/payment-evidences/{id}/image`, solo para participantes, incluso tras cierre o cancelación.
- Notificaciones privadas: `GET /api/me/notifications` con `limit`, `offset` y `unread=true` opcional. Los avisos de acuerdos, comprobantes y reseñas se guardan en la misma transacción que su actividad. `POST /api/me/notifications/read` acepta `ids` opcionales; sin ellos marca todas las propias y una lista vacía no cambia nada. `GET /api/me/summary` cuenta exactamente mensajes, conversaciones y notificaciones no leídos.
- Polling incremental: `GET /api/conversations/{id}/messages?after=UUID&limit=100` devuelve mensajes posteriores al cursor en orden estable. `include_messages=false` en el detalle permite refrescar los acuerdos sin volver a descargar mensajes. `POST …/messages` admite `clientId` UUID: un reintento con el mismo texto no duplica el envío; reutilizarlo con otro contenido responde 409.
- Páginas y filtros: `X-Total-Count` en catálogo, publicaciones propias, favoritos, conversaciones y notificaciones. Catálogo por `seller_id`, publicaciones propias por `status`, conversaciones por `listing_id` y `unread=true`. Los avisos incluyen `is_favorite` del usuario actual; el perfil público incluye `active_listings_count` (disponibles y reservados).
- Reportes: `POST /api/listings/{id}/reports` con `reason` obligatorio (`prohibited_item`, `misleading`, `suspected_fraud`, `offensive`, `other`) y `detail` opcional de hasta 1000 caracteres. Devuelve `id` y `status` como recepción. No permite reportar el aviso propio (403 `report.own`) ni uno retirado ajeno (404). Un estudiante mantiene un único reporte abierto o en revisión por aviso (409 `report.already_open`); puede enviar otro después del cierre. `under_review` se muestra solo al dueño y se omite en las respuestas a terceros, incluidos catálogo, detalle y favoritos. El reporte no cambia la disponibilidad ni aplica sanciones automáticas (US28).
- Soporte autenticado: `POST /api/support` con `subject` (texto obligatorio, hasta 100) y `body` (hasta 2000) devuelve el ticket recibido; `GET /api/me/support?limit=100&offset=0` muestra solo los tickets propios, con `X-Total-Count` y `Cache-Control: no-store`. Estados: `open`, `reviewing`, `closed`. Los visitantes usan `POST /api/support/guest` con `email`, `subject` y `body`, sin sesión: responde 201 con `{id,status}` después de guardar la consulta. El correo puede ser externo a UPC. No existe búsqueda pública del ticket ni se vincula a una cuenta por coincidencia de correo. El equipo responde al contacto suministrado y revisa la cola con el procedimiento de abajo.

Web: cookie host-only `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/api` y `credentials: include`. Móvil: bearer en almacenamiento seguro. Las mutaciones exigen `X-UPCX-Client: web` o `mobile`. CORS admite únicamente los orígenes exactos de `WEB_ORIGIN` (separados por comas; en local, `http://127.0.0.1:4200` y `http://localhost:4200`). Para el formulario público de la landing publicada, añadir `https://upc-x.github.io` (sin la ruta `/Landing-Page`). `Retry-After`, `X-Request-Id` y `X-Total-Count` quedan expuestos a los clientes autorizados.

Solo correos del dominio exacto `@upc.edu.pe`. Contraseñas y OTP usan BCrypt. Código de diez minutos y cinco intentos; reenvío con un minuto de espera. Sesiones opacas de doce horas; recuperar contraseña revoca todas. Las transiciones de identidad serializan cambios por estudiante.

Fotos JPEG/PNG hasta 5 MB y 20 megapíxeles, recodificadas sin metadatos. Fotos de producto públicas; comprobantes privados que no pueden publicarse como fotos de producto. Un comprobante no certifica el pago.

Reserva exclusiva y cierre bilateral transaccionales. Una sola confirmación no completa la entrega ni habilita reseñas. A lo sumo un acuerdo abierto por conversación: tras una cancelación o una inasistencia se puede proponer otro en el mismo chat, hasta tres no concretados (`upcx.deals.max-unsuccessful`). La inasistencia se declara desde 15 minutos después del encuentro (`upcx.deals.no-show-wait`), sin confirmaciones de entrega, y libera la reserva. Una oferta continua nunca se reserva ni se vende: el mismo comprador puede coordinar otra compra tras completar la anterior. Mensajería por polling.

## Arquitectura

Monolito modular con los contextos del informe. Cada paquete `pe.edu.upc.upcx.<contexto>` separa `domain` (agregados, value objects, comandos y consultas), `application` (servicios de comandos y de consultas), `infrastructure` (repositorios `JdbcClient`, correo y almacenamiento) e `interfaces` (REST y fachadas `acl` para los demás contextos).

| Contexto | Componente C4 | Rutas |
|---|---|---|
| `shared` | Entrada y seguridad | Cabecera de cliente, límite de intentos, CORS, errores, mensajes, `/api/openapi.json`, `/api/docs` y el planificador de mantenimiento |
| `iam` | Identidad y perfil · adaptador de correo | `/api/auth/*`, `PUT /api/me/profile` |
| `media` | Adaptador de medios | `/api/images` |
| `marketplace` | Catálogo y disponibilidad | `/api/listings`, `/api/meta`, `/api/me/listings`, `/api/me/favorites` |
| `communication` | Conversaciones y mensajes | `POST /api/listings/{id}/contact`, `/api/conversations` y sus mensajes |
| `transactions` | Acuerdos y reputación | `…/deal`, `…/reviews`, `…/payment-evidences`, `/api/students/{id}`, `/api/me/history` |
| `support` | Recepción de irregularidades y ayuda | `POST /api/listings/{id}/reports`, `POST /api/support`, `GET /api/me/support` |

Las dependencias bajan en ese orden y solo cruzan fachadas `acl`. Para no formar ciclos, `marketplace` y `communication` declaran los puertos `ListingCoordinations` y `ConversationDeals`, que `transactions` implementa. Se conserva el orden de bloqueo aviso → acuerdo → comprobante. Las escrituras pasan por agregados con reglas (`Listing`, `Deal`, `Challenge`); las lecturas son consultas SQL que devuelven el contrato tal cual. El perfil público y el historial viven en `transactions` porque se calculan desde acuerdos y reseñas.

`support` usa IAM para la identidad y la fachada de marketplace para bloquear y marcar un aviso. El índice parcial de V11 y el bloqueo de aviso protegen el reporte abierto contra envíos simultáneos. La recepción del reporte y su marca se revierten juntas si la transacción falla.

Los mensajes se resuelven por clave: `messages.properties` (inglés) y `messages_es.properties`. Sin `Accept-Language` la respuesta es en inglés. `es-419` selecciona el español. Los errores responden `{message, code}`: `code` es la clave del mensaje y no cambia con el idioma, así que los clientes deciden con ella.

## Verificar

```bash
./mvnw verify
python3 scripts/check_contract.py
python3 scripts/smoke.py
python3 scripts/smoke_mvp.py
```

`check_contract.py` valida el documento y comprueba que Bruno tenga exactamente una petición por operación. Maven necesita PostgreSQL. Los recorridos HTTP necesitan API y Mailpit; crean datos sintéticos en una base local/CI descartable. No ejecutarlos contra el despliegue compartido ni producción. CI verifica los cambios antes de promoverlos.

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
| `BREVO_API_KEY` | Opcional: primer respaldo de correo |
| `MAILJET_API_KEY`, `MAILJET_SECRET_KEY` | Opcional: segundo respaldo de correo |
| `MODERATION_EMAIL` | Buzón del responsable que recibe el aviso de cada reporte |

`production` exige base de datos, cookies seguras, R2 y Resend, y conserva archivos fuera del disco efímero. Local: `MEDIA_STORAGE=local` y `MAIL_PROVIDER=smtp` para volumen de fotos y Mailpit.

Staging no envía correos: `deploy/Dockerfile.staging` define `STAGING_MAIL_PROVIDER=log` y cada mensaje queda en su log con el texto `Correo de staging, no enviado`, así que las pruebas no gastan el cupo de producción ni llegan a un buzón real. El código se lee en Render → `upcx-staging` → Logs. Para comprobar la entrega real, definir `STAGING_MAIL_PROVIDER=resend` en el panel mientras dure la prueba y quitarla al terminar. Con un origen que no contenga `staging`, el modo `log` impide arrancar.

Si Resend rechaza un envío o no responde, el código pasa a Brevo y después a Mailjet. Cada respaldo entra solo si tiene su clave y usa el mismo `MAIL_FROM`, por lo que su dominio debe quedar verificado en ese proveedor antes de configurarla. Al arrancar, el log nombra los proveedores activos. Cuando ninguno acepta el correo la API responde 503 con `mail.daily_quota` (el cupo diario de Resend vuelve a medianoche UTC, 19:00 en Perú), `mail.monthly_quota` o `mail.unavailable`.

En Namify/.TECH añadir CNAME `api` al destino de Render y los registros exactos de Resend para `notifications.upcx.tech`. Esperar verificación DNS/TLS antes de la entrega. Configurar credenciales como secretos, fuera de Git.

Render Free se suspende por inactividad. Salud: `/actuator/health/liveness`, sin consulta a la base; `/actuator/health/readiness` comprueba la base bajo demanda. Pool de hasta cinco conexiones que cierra las inactivas. Mantenerse dentro de las cuotas de proveedores.

Para conservar fotos locales existentes al cambiar a R2, copiarlas previamente al bucket con sus claves UUID. Las migraciones conservan referencias, pero no trasladan archivos.

Antes de promover V8 y V9 (contrato 0.4.0), crear una rama o un respaldo de Neon y ensayar su restauración: el rollback de Render reutiliza un artefacto anterior, pero no revierte migraciones. Web y móvil del mismo corte se promueven junto con la API.

`/api/meta` conserva los valores guardados (`campuses`, `categories`, `conditions`, `types`) y agrega `*_options` con `value` y `label` según `Accept-Language`. `suggested_meeting_point_options` ofrece ese mismo formato agrupado por sede: los lugares son sugerencias de UPC-X, sin aval oficial de la universidad. El correo del código usa ese mismo idioma.

Cinco minutos después de arrancar, y después cada seis horas, el hilo de mantenimiento ejecuta las tareas de cada contexto. `iam` borra las sesiones vencidas y los códigos vencidos hace más de un día: ese margen permite que un código de registro reenviado conserve el nombre y la contraseña elegidos. `communication` borra las notificaciones leídas hace más de 90 días; las no leídas se conservan. `transactions` vence, mediante el agregado `Deal`, los acuerdos `agreed` que nadie confirmó siete días después del encuentro (`upcx.deals.expiry-grace`): pasan a `cancelled`, liberan la reserva, registran el evento `expired` sin actor y avisan a ambas personas (`deal_expired`). Cada acuerdo vence en su propia transacción y respeta el bloqueo aviso → acuerdo. Una tarea que falla queda en el log y se reintenta en la siguiente ejecución, sin detener el arranque ni las demás tareas.

Consultas de solo lectura para el embudo, sobre datos sintéticos o de producción según el entorno:

```sql
SELECT date_trunc('week', created_at) AS week,
 count(*) FILTER (WHERE type='proposed') AS proposals,
 count(*) FILTER (WHERE type='accepted') AS agreements,
 count(*) FILTER (WHERE type='confirmed') AS confirmations,
 count(*) FILTER (WHERE type='expired') AS expirations
FROM deal_events GROUP BY 1 ORDER BY 1;
SELECT kind, count(*) FROM notifications GROUP BY kind ORDER BY count(*) DESC;
```

Los logs incluyen `[req:...]` y cada respuesta lleva el mismo `X-Request-Id`, también los rechazos de CORS, del límite de intentos y de la cabecera de cliente. CORS lo expone para que la web pueda leerlo. SpotBugs con FindSecBugs, y PMD/CPD, publican reportes en la CI sin frenar el build.

## Límites por estudiante

Los POST de mensajes, reportes, soporte y comprobantes se limitan después de obtener la identidad verificada. El presupuesto pertenece al estudiante y a la categoría: se comparte entre sesiones y recursos. Los reintentos de escritura y los rechazos posteriores de dominio consumen presupuesto; un cuerpo que no supera la validación de campos no llega al guardia. Las consultas, las marcas de lectura de chat y las marcas de lectura de notificaciones no consumen este presupuesto.

| Configuración | Solicitudes predeterminadas | Ventana |
|---|---:|---|
| `upcx.rate-limits.messages.limit` / `.window` | 60 | `1m` |
| `upcx.rate-limits.reports.limit` / `.window` | 5 | `1h` |
| `upcx.rate-limits.support.limit` / `.window` | 5 | `1h` |
| `upcx.rate-limits.evidence.limit` / `.window` | 10 | `10m` |

La categoría de comprobantes incluye carga, recepción y discrepancia. Se configuran como propiedades Spring (por ejemplo, `UPCX_RATE_LIMITS_REPORTS_LIMIT=8` y `UPCX_RATE_LIMITS_REPORTS_WINDOW=1h`). Un exceso responde 429 `{message, code: "request.rate_limited"}` y `Retry-After` en segundos. El límite de autenticación sigue siendo 30 solicitudes por IP y ruta por minuto. Ambos guardias usan ventanas en memoria acotada a 10 000 claves; se reinician al arrancar cada instancia. Un despliegue con varias réplicas necesitará un almacén compartido para mantener cuotas globales.

## Revisión de reportes y soporte en Neon

El equipo autorizado consulta las colas desde la consola SQL de la base correspondiente. No existe un rol ni un endpoint de moderación en este corte. El texto de las solicitudes es privado: no copiarlo a capturas o exportaciones de evidencia; usar datos sintéticos para demostrar el flujo.

```sql
SELECT r.id,r.listing_id,r.reason,r.detail,r.status,r.created_at
FROM reports r WHERE r.status IN ('open','reviewing') ORDER BY r.created_at,r.id;

SELECT id,student_id,contact_email,subject,body,status,created_at
FROM support_tickets WHERE status IN ('open','reviewing') ORDER BY created_at,id;
```

Para revisar o cerrar un reporte, sustituir todas las apariciones de `REPORT_UUID` por su id. Mantener el bloqueo de aviso antes de modificar el caso: es el mismo orden que usa la API y evita perder una marca cuando llega otro reporte. Elegir `reviewing` o `closed` según corresponda; al cerrar, la marca sigue activa si existe otro caso abierto o en revisión.

```sql
BEGIN;
SELECT l.id FROM listings l JOIN reports r ON r.listing_id=l.id
WHERE r.id='REPORT_UUID'::uuid FOR UPDATE OF l;
UPDATE reports SET status='closed' WHERE id='REPORT_UUID'::uuid;
UPDATE listings l SET under_review=EXISTS (
 SELECT 1 FROM reports r WHERE r.listing_id=l.id AND r.status IN ('open','reviewing')
) WHERE l.id=(SELECT listing_id FROM reports WHERE id='REPORT_UUID'::uuid);
COMMIT;
```

Los tickets no cambian la disponibilidad de un aviso. Para pasar uno a revisión o cerrarlo, sustituir `TICKET_UUID` y elegir el estado:

```sql
UPDATE support_tickets SET status='reviewing' WHERE id='TICKET_UUID'::uuid;
-- UPDATE support_tickets SET status='closed' WHERE id='TICKET_UUID'::uuid;
```

V11 añade tablas y una columna con valor predeterminado sin reescribir estados del catálogo. Las pruebas incluyen privacidad del indicador y los tickets, permisos, campos obligatorios, una carrera de reportes duplicados, reversión atómica y cuotas con reloj controlado. Los escenarios BDD están en `src/test/resources/features/support`, incluidos recepción pública y correo inválido de US50. V13 amplía soporte con un contacto alternativo a la identidad del estudiante; los tickets existentes conservan su relación y privacidad.


## Incremento 0.8.0 y verificación conjunta

- `PUT /api/me/profile` admite un número de cobro nuevo o cambiado de exactamente nueve dígitos. `null` o vacío lo elimina. Un valor anterior sin cambiar puede conservarse al editar otros campos; los clientes solicitan corregirlo antes de compartirlo. `400 profile.payment_phone_invalid` identifica un cambio inválido. El número sigue privado; el vendedor lo comparte únicamente mediante una acción explícita de envío de mensaje en una conversación propia.
- `GET /api/students/{id}` añade `completed_deals_count`, total exacto de compras y ventas completadas, independiente de la página de reseñas. `sales_count` mantiene su significado de ventas. El desglose y el promedio siguen contando la reseña más reciente por autor; valoraciones positivas son las de 4 y 5 estrellas.
- La recepción pública tiene un presupuesto independiente por dirección resuelta por el servidor: cinco consultas por hora. Configuración: `upcx.rate-limits.guest-support.limit` y `.window`. Una respuesta 429 incluye `Retry-After`. El perfil de producción ya usa el procesamiento nativo de cabeceras de proxy de Tomcat; conservar la confianza limitada a proxies internos y comprobar la IP resuelta al configurar el alojamiento.
- Consultas de visitantes y de usuarios se revisan en la misma cola privada. No copiar mensajes, correos, tokens ni comprobantes reales al informe. Las demostraciones técnicas utilizan datos sintéticos.

## Incremento 0.9.0: seguridad entre personas

- `POST`/`DELETE /api/students/{id}/block` y `GET /api/me/blocks`. Un bloqueo cierra el contacto nuevo en ambos sentidos con `403 contact.closed`, sin decir quién bloqueó: abrir conversación, enviar mensajes, y proponer, reprogramar o aceptar acuerdos. El historial sigue visible y un acuerdo abierto se puede cancelar, confirmar o cerrar por inasistencia, para que ninguna reserva quede atrapada. Los avisos de cada persona salen del catálogo de la otra.
- `POST /api/students/{id}/reports` registra un reporte sobre una persona, con una conversación compartida y un mensaje suyo como referencia opcional. No aplica sanciones ni avisa a la persona reportada.
- Cada reporte, sobre una persona o sobre un aviso, envía después de guardarse un correo a `MODERATION_EMAIL` con su identificador y motivo, sin nombres, correos ni detalle. Si el envío falla o la variable falta, el reporte se conserva y el log lo indica. Revisar con:

```sql
SELECT id,reporter_id,reported_id,conversation_id,message_id,reason,detail,status,created_at FROM student_reports WHERE status<>'closed' ORDER BY created_at;
-- UPDATE student_reports SET status='reviewing' WHERE id='REPORTE_UUID'::uuid;
-- UPDATE student_reports SET status='closed' WHERE id='REPORTE_UUID'::uuid;
```

V14 solo añade tablas. La cola de moderación con responsable y tiempos de respuesta sigue pendiente.

- `POST /api/me/deletion/code` y `POST /api/me/deletion` eliminan la cuenta con un código enviado al correo. Un acuerdo abierto la impide con `409 account.open_deals`, antes de gastar un código. Quien ya no tiene acceso a su correo lo pide desde la recepción pública de soporte.
- Eliminar retira los avisos en oferta, borra sus fotos del almacenamiento, sesiones, códigos, favoritos, notificaciones y bloqueos, y vacía el perfil. La fila queda como «Cuenta eliminada» con un correo aleatorio, de modo que la dirección puede registrarse otra vez.
- Se conservan, porque también son el registro de la otra persona: conversaciones y mensajes, acuerdos cerrados, avisos vendidos, comprobantes, reseñas, reportes y tickets. **Su plazo de conservación no está decidido** y requiere aprobación del responsable con asesoría legal (Ley 29733) antes de publicar la política. V15 solo añade una columna y amplía un `CHECK`.
- `POST /api/me/terms` registra qué versión de los términos aceptó cada estudiante y cuándo; `GET /api/auth/me` indica `terms_version` y `terms_accepted`. El registro puede traer `termsVersion`, que cuenta al comprobar el correo. Hasta aceptar, publicar, editar, contactar, escribir, acordar y reseñar responden `403 terms.acceptance_required`; leer, cerrar lo que ya está abierto, bloquear, reportar, pedir ayuda y eliminar la cuenta no esperan. La versión vigente está en `CurrentTerms` y los clientes la muestran junto al texto: cambiar el texto exige subirla en los tres repositorios. V16 solo añade una tabla y una columna. **El texto legal definitivo sigue pendiente de aprobación.**
- Entrar no gasta correo. `POST /api/auth/code` y `POST /api/auth/code/verify` desaparecen y la app entra con correo y contraseña, como la web. Un estudiante recibe un código para verificar su correo, y otro solo si recupera el acceso o elimina su cuenta. Quien se registró por código crea su contraseña desde recuperación.
- La sesión de la app dura 30 días desde su último uso y la de la web sigue en 12 horas. Recuperar la contraseña las cierra todas, también la de un teléfono perdido. V17 solo añade `sessions.renewable`; la restricción de `challenges` sigue admitiendo `login` para poder volver a la versión anterior.
- Cada cuenta recibe un código por minuto y cinco al día (`auth.code_daily_limit`). En producción, cada conexión puede hacer 30 solicitudes por hora entre registro, reenvío y recuperación (`auth.too_many_codes`).

Los workflows `integration.yml`, `deploy.yml` y `distribute-android.yml` implementan comprobación de los tres repositorios, promoción por commit exacto y distribución QA. Configuración, requisitos y recuperación: [runbook de entrega](docs/release-runbook.md). Los Blueprints en `deploy/` son propuestas para entornos separados: su existencia no acredita recursos desplegados.

El integrador necesita los tres commits publicados y una credencial de lectura para los repositorios privados. Genera un handoff sintético temporal que nunca se publica como artefacto. El contrato, Bruno, Cucumber y los recorridos HTTP se comprueban antes de sellar el candidato. Las entrevistas, auditorías, activación de proveedores y prueba en dispositivo físico se registran solo cuando se realizan.

## Eficiencia 0.10.0

El [plan](docs/efficiency-plan.md), los [resultados y pendientes](docs/rendimiento.md) y la [evaluación nativa](docs/native-evaluation.md) distinguen código comprobado de infraestructura y pruebas físicas pendientes. Este corte aún no está desplegado ni se envió en una nueva QA.

Login usa BCrypt 10, verifica sin retener conexión ni bloquear la cuenta, migra hashes antiguos al entrar y devuelve `student` junto al token/mensaje. Los códigos nuevos usan coste 6 y mantienen cinco intentos/diez minutos. El correo sale después de cerrar la transacción y devolver la conexión al pool. Un fallo de entrega conserva el error 503 y borra el nuevo código, de modo que no consume la espera ni el cupo diario; los códigos anteriores siguen revocados.

Fotos nuevas usan `listing/UUID/full` y `listing/UUID/thumb`, MIME JPEG/PNG real y caché inmutable. Subir no retiene transacción; un fallo de persistencia compensa los objetos. Las fotos sin publicación se limpian después de 24 horas. `R2_PUBLIC_BUCKET` y `MEDIA_URL` habilitan fotos públicas separadas de los comprobantes. `MEDIA_URL` exige además `CLOUDFLARE_ZONE_ID` y `CLOUDFLARE_PURGE_TOKEN`: sin ellos la API no arranca, porque una foto eliminada seguiría servida por el CDN. Sin esas variables sigue funcionando el almacenamiento privado/local. Con `MEDIA_URL`, `GET /api/images/{id}` responde 302 cacheable sin leer la base; los comprobantes nunca están en ese bucket, así que su identificador solo lleva a un 404 del CDN. Por eso `MEDIA_URL` se define cuando la migración de fotos ya terminó. La migración y el orden de activación de clientes están en el runbook. Las cuotas de `upcx.rate-limits.images.limit/window` protegen la carga de fotos.

`GET /api/meta` permite caché pública una hora y varía por idioma; CORS conserva preflight hasta un día. `GET /api/conversations/{id}?include_messages=false` admite `If-None-Match` y devuelve ETag/304 después de autorizar al participante. El validador incluye nombres, foto, disponibilidad, bloqueos y actividad (incluida expiración automática); no usa solo last_activity_at. El detalle incorpora `listing_photo_id`. `POST …/messages?return=message` devuelve el único mensaje entregado y conserva clientId idempotente; omitirlo mantiene la respuesta anterior.

Docker extrae el JAR y entrena CDS durante build, sin servicios externos, sobre el mismo JRE de ejecución; la imagen no se construye si la JVM rechaza el archivo. El adaptador R2 se crea al primer uso. Hikari conserva conexiones inactivas hasta cuatro minutos con mínimo cero; Tomcat limita hilos a 16, con dos de reserva. Las optimizaciones medidas, sus límites y los comandos reproducibles se registran en rendimiento.md.
