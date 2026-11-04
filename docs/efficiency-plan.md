# Plan de eficiencia de UPC-X

> **Estado: ejecutado el 3-nov-2026, salvo el Corte F, descartado por sus criterios de salida** ([evaluación](native-evaluation.md)). Producción y staging corren 0.10.0. Los resultados están en [rendimiento.md](rendimiento.md). Este documento se conserva como registro de lo decidido: sus cifras de partida y sus reglas de ejecución son de ese momento.

## Contexto

Luis notó entre 10 y 20 s al entrar, fotos lentas y el aviso «El servidor tardó demasiado». Pidió un plan para optimizar todas las esperas de la app, por código o con estrategias, **priorizando la eficiencia sobre lo que digan el README o el informe**. Sigue vigente el presupuesto cero: solo planes gratis.

Decisiones de Luis (2026-11-03):
- Mover el DNS de `upcx.tech` a Cloudflare para servir fotos desde `media.upcx.tech`.
- La app y la web reducen las fotos antes de subirlas; el servidor limpia el JPEG sin redibujarlo.
- BCrypt baja de coste 12 a 10.

Idea central: **a 0,1 CPU, cada segundo de CPU cuesta unos 10 s reales.** Por eso el trabajo se saca del servidor (al cliente o a Cloudflare) y nada que ya se conozca espera a la red.

## Qué se encontró

| Punto | Dato | Origen |
|---|---|---|
| Despertar | 124 s en total. Spring 103 s, proceso 113 s; Render solo unos 4 s antes de la JVM | Medido; log del 2-nov |
| Reparto del arranque | Hasta `main` 18 s · contexto 32 s · primera conexión a la BD 8,6 s · Flyway 5 s · resto de beans 35 s | Log del 2-nov |
| Ruta simple desde Lima | 0,16 s; TLS termina en Cloudflare Lima (unos 20 ms), así que el costo es Lima→Ohio más la app | Medido hoy |
| Login | 2,0–2,1 s con cuenta inexistente: BCrypt 12, con fila bloqueada y conexión retenida | Medido hoy; `AuthService.java:147-154` |
| BCrypt al arrancar | `dummyHash` se calcula al crear el bean | `AuthService.java:39` |
| Primera consulta tras 60 s | 0,85 s frente a 0,17 s: el pool cierra conexiones a los 60 s | Medido hoy; `application.properties:37-40` |
| Foto sintética de 12 MP | JPEG 1,95 MB → PNG **18,43 MB**. A 1600 px: JPEG 146 KB. A 480 px: JPEG 16 KB | Medido local |
| CPU por foto | Decodificar y escribir PNG: 2,4 s local ≈ 1 min en Render (factor 25, estimado). Supera el límite de 30 s de los clientes | Estimado |
| Cuotas con PNG | 5 GB de Render ≈ 270 vistas de foto; al agotarse se suspenden **todos** los servicios Free. 10 GB de R2 ≈ 550 fotos | Calculado |
| GitHub Actions | **868 de unos 2000 min usados al 3-nov.** Candidato: 27 min. Al agotarse se bloquean CI y despliegues | Medido |
| Web | Entrada de 606 KB (171 KB brotli); `/assets` sin caché larga; preflight en cada GET; solo usa 4 componentes de PrimeVue | Medido y código |
| App | `/auth/me` bloquea la apertura; nada guardado en disco salvo token e idioma; fotos sin caché en disco ni `cacheWidth`; 20 s de límite sin reintento | Código |

Descartado tras comprobarlo: no hay N+1 de fotos, no hay `UPDATE` de sesión por petición, Render ya comprime con brotli, Neon y Render están en Ohio, y la landing no tiene problema de CORS en producción.

## Metas (a comprobar con la medición del Corte 0)

| Flujo | Hoy | Meta |
|---|---|---|
| Abrir la app con sesión | 2–8 s con spinner; error a los 20 s si duerme | Contenido en menos de 1 s desde disco, también con servidor dormido |
| Despertar | 124 s | Menos de 15 s con binario nativo; menos de 50 s si queda en JVM |
| Entrar | 10–20 s observados | Menos de 1,5 s con servidor despierto |
| Foto en catálogo | Hasta 18 MB | Unos 30 KB; instantánea desde disco |
| Publicar 5 fotos | Más de 2 min o fallo | Se suben en segundo plano; «Publicar» en menos de 1 s |
| Abrir aviso o chat | Spinner, hasta 4 peticiones en serie | Instantáneo con datos ya conocidos |
| Enviar mensaje | 0,3–3 s | Instantáneo, optimista |

## Sin comprobar todavía

El límite de uso cortó estas comprobaciones. Son lo primero al retomar y pueden cambiar detalles del plan:
- **Revisión contra el código, sin terminar:** qué rompen el 302 y el JPEG en pruebas y smokes; si `last_activity_at` cubre todo lo que ve el sondeo (si no, el ETag del Corte E dejaría datos viejos); carreras del login fuera de la transacción; pantallas que dependen de un perfil fresco (términos); bloqueantes reales de nativo; efectos de cambiar `integration.yml` y los Dockerfile; uso de `X-Total-Count`; CORS del precalentamiento.
- **Fuentes externas sin confirmar:** UptimeRobot gratis sin horarios, `CopyObject` de R2 entre buckets y el parámetro `memCacheWidth`.
- **Caché AOT, razonado pero sin probar:** el entrenamiento arranca el contexto y Flyway pide base durante el build; además debe usar los mismos flags de GC que producción.

## Reglas de ejecución

- Cada corte va en `feature/*` o `chore/*` desde `develop`, por PR y con CI verde. `main`, producción y cada envío de Firebase requieren el OK de Luis en ese momento.
- **Hasta que termine la QA (9), prevista el 4-nov, no se despliega en staging** salvo OK de Luis. El desarrollo avanza en ramas.
- La API cambia solo de forma compatible, para que QA (9) y producción 0.8.0 sigan funcionando.
- Máximo dos envíos de Firebase en todo el plan: cada uno avisa a cinco personas.
- Solo datos sintéticos. Las claves y cuentas las maneja Luis. El README, el runbook y el informe se actualizan a la nueva realidad.

---

## Corte 0 · Medir y frenar el consumo de CI

**Banco de pruebas.** Nuevo `scripts/perf_bench.py`: levanta la imagen con `docker run --cpus=0.1 -m 512m` contra Postgres local y datos sintéticos a escala (5000 avisos, 20 000 mensajes). Mide arranque hasta `liveness`, login, `/auth/me`, catálogo, subida de foto y `EXPLAIN` de las consultas pesadas. Sirve también contra staging con una cuenta sintética. Resultados en `docs/rendimiento.md`.

**App.** Marcas de tiempo en modo profile: hasta el primer frame y hasta el catálogo con contenido.

**CI.** `integration.yml`:
- Comprobar por API que `ci.yml` pasó en ese SHA exacto, en lugar de repetir móvil (563 s), API (145 s) y web (84 s).
- Cachés de Gradle, pub, Flutter, NDK y Playwright.
- `concurrency` con cancelación y `paths-ignore` para docs en los `ci.yml`.
- Artefactos: `integration-reports` solo si falla y con 2 días en vez de 7 (`integration.yml:209`). Los 25,77 GB-hora de tres días equivalen a unos 0,36 GB de promedio, frente a los 0,5 GB incluidos (calculado).

El banco mide también el **primer login tras arrancar**, sin JIT: es la explicación probable de los 10–20 s de Luis, aún sin medir.

Meta: candidato de 27 a unos 13 min. Como el candidato se lanza desde `main`, este archivo debe llegar a `main`: no despliega, pero requiere el OK de Luis. Reserva si aun así se agota: repos públicos dan minutos ilimitados y runners de 16 GB, pero exponen el código, y es decisión de Luis.

## Corte A · Alivio inmediato, sin cambiar el contrato

**API**
- `AuthService.java:38-39`: BCrypt 10 y `dummyHash` como literal precalculado. Rehacer el hash al entrar si la cuenta sigue en coste 12.
- `AuthService.java:147-154`: leer, verificar fuera de la transacción, y luego transacción corta que revisa que el hash no cambió e inserta la sesión. `Semaphore(2)` alrededor de BCrypt.
- `AuthService.java:100`: los códigos de un solo uso pasan a BCrypt coste 6 (unos 30 ms, calculado). El hash guarda su coste, así que los códigos ya emitidos siguen valiendo. Para detectar las cuentas en coste 12 no sirve `upgradeEncoding`, que solo detecta costes menores.
- `AuthService.java:103`: enviar el correo tras el commit, para no retener fila ni conexión durante el envío. Si falla, se invalida el código y se responde el mismo error de hoy.
- `R2MediaStorage.java:43-52`: cliente S3 perezoso.
- `OperationScheduler.java:22-32`: el mantenimiento pasa a segundo plano, 5 min después de arrancar.
- `application.properties:37-40`: `idle-timeout=240000`, con `minimum-idle=0`. Se cierran antes de los 5 min de Neon, así que no gasta CU-horas extra. Tomcat: `threads.max=16`, `min-spare=2`.
- `SecurityConfiguration.java:30-38`: `setMaxAge(86400)`. `/api/meta`: `public, max-age=3600` y `Vary: Accept-Language`. `ImageResponses.java:14`: `max-age=31536000, immutable` para fotos.
- Límite por estudiante en `POST /api/images`, con `StudentRateLimiter`.
- `Dockerfile` y `deploy/Dockerfile.staging`: JAR extraído más AppCDS o caché AOT (JDK 25) y los flags que gane el banco (`TieredStopAtLevel=1`, `Xss512k`, inicialización perezosa con `@Lazy(false)` en el planificador, exclusión de métricas no expuestas).

**Web**
- `apiClient.ts:100`: no enviar `X-UPCX-Client` en GET y HEAD (la API no lo exige, `ClientHeaderFilter.java:19-20`), lo que elimina esos preflights.
- `/assets/*` con `immutable` en el sitio estático de Render, igual que `HostedWebConfiguration.java:41-45` en staging.
- `<link rel="preload">` de `config.json`.

## Corte B · Fotos

**Infraestructura (con Luis; puede empezar hoy, no afecta a staging)**
1. Crear la zona `upcx.tech` en Cloudflare Free, en la cuenta de R2. Copiar y comprobar a mano `api`, `app` y todos los de `notifications` (Resend), con `api` y `app` en modo solo DNS.
2. Cambiar los nameservers en Namify (desactivar DNSSEC antes si está activo). Comprobar cada registro y el dominio en Resend.
3. Crear los buckets públicos `upcx-public` y `upcx-public-staging` con `media.upcx.tech` y `media-staging.upcx.tech`. Los comprobantes siguen en el bucket privado. Luis amplía el token de R2.

**API (contrato 0.10.0)**
- Nuevo `JpegSanitizer`, Java puro: recorre los segmentos, conserva lo necesario para decodificar (y el APP14 de Adobe, que define los colores), elimina el resto de APPn y COM, corta tras EOI, rechaza CMYK y valida dimensiones sin decodificar. Reconstruye un EXIF mínimo solo con `Orientation`, porque `ImageIO.read` hoy la ignora y las fotos verticales de cámara probablemente salen giradas (por comprobar).
- `POST /api/images` acepta `file` (hasta 1600 px) y `thumb` (hasta 480 px). Claves `listing/<id>/full.jpg` y `.../thumb.jpg`, con `Cache-Control` inmutable.
- Sin `thumb` (clientes antiguos): se limpia igual, sin decodificar, y los mismos bytes se guardan como `full` y `thumb`. Un `PngSanitizer` mínimo cubre los PNG que aún suban. Así ImageIO sale del servidor en este corte, sin paso temporal.
- `ImageService.java:38-48`: limpiar y subir **antes** de abrir la transacción. `PaymentEvidenceCommandService.java:38-50`: subir antes de tomar los bloqueos; borrar el objeto si la transacción falla.
- `GET /api/images/{id}`: 302 a `media` (`?variant=thumb` a la miniatura), sin consultar la base, así los clientes instalados ya no gastan CPU ni salida de Render. Un comprobante no está en el bucket público y da 404. Con almacenamiento local sigue enviando los bytes.
- Tarea única que copia los PNG existentes a las claves nuevas sin decodificar (`CopyObject` de R2, o GET y PUT si no se confirma), con su tipo real. Se esperan pocas fotos antiguas: seguirán pesadas, pero sin gastar Render.
- Nueva `MaintenanceTask` que borra imágenes sin aviso tras 24 h, necesaria por la subida anticipada; hoy ninguna de las tres tareas lo hace.
- Al eliminar una cuenta se borran ambas variantes y se purga la caché por URL (token de Cloudflare limitado a esa zona; un fallo queda en el log).

**Móvil**
- `flutter_image_compress` (1600 px q80 y 480 px q70, orientación corregida, sin EXIF) y `cached_network_image` (con `memCacheWidth`) en `upcx_widgets.dart:303`. Tarjetas y listas usan `thumb`; galería usa `full` y `allowImplicitScrolling`.
- `publish_screen.dart:238`: subir al elegir, dos a la vez, con progreso por foto. `listing_repository.dart:27-30`: conservar los id al reintentar.
- `evidence_screen.dart:137-139`: comprobantes a 2000 px q85, sin caché en disco.
- URL base por `--dart-define=MEDIA_URL`; si falta, usa el 302 de la API.

**Web**
- `publicationState.ts:117-123` y `PublicationPhotos.vue:25-36`: reducir con `createImageBitmap` y canvas, subir al elegir, `createObjectURL` en vez de base64.
- `mappers/marketplace.ts:54,63`: `mediaBase` desde `config.json`. `<img>` con `srcset`, `loading="lazy"`, `decoding="async"`, y galería que no descarga todo de golpe (`ListingGallery.vue:16,26`).

## Corte C · Servidor dormido sin error

- **Móvil** `upcx_api.dart`: lecturas con reintento automático hasta 150 s. Antes de escribir, `ensureAwake()` si la última respuesta fue hace más de 10 min. Precalentar al abrir la app y al ver el acceso. Aviso «Despertando el servidor» a los 4 s. `IOClient` con `idleTimeout` de 60 s (hoy 15 s, y el sondeo de 30 s reabre TLS).
- **Web** `apiClient.ts:57`, `router/index.ts:155-161` y `SessionErrorView.vue`: la misma lógica; la pantalla de error solo al agotar el plazo.
- **Landing** `js/support.js` y `js/main.js:225-228`: plazo, mensaje progresivo y precalentamiento al enfocar el formulario.
- **Mantener despierto:** cron-job.org (gratis) a `liveness` cada 10 min, de 06:00 a 24:00 de Lima. Son 558 h al mes y dejan 192 h para staging y noches. Sustituye a UptimeRobot, cuyas 24 h superan las 750 h con dos servicios y que, según recuerdo, no permite horarios gratis (por confirmar). Staging se mantiene despierto solo en ventanas de prueba. Esto revierte `docs/release-runbook.md:76`.

## Corte D · Abrir y navegar al instante

**Móvil**
- Nuevo `lib/core/cache/json_cache.dart` (`path_provider`): primera página del catálogo, `meta`, perfil, guardados y bandeja. Va en el directorio de caché, porque el manifiesto no define `allowBackup` y el resto de datos puede entrar en las copias de Android. Se borra al cerrar sesión. No guarda mensajes ni comprobantes.
- `session_controller.dart:34-50` y `app_router.dart:48-53`: con token y perfil guardados, entrar de inmediato y validar en segundo plano; un 401 lleva a acceso.
- `POST /auth/login` añade `student` (`AuthController.java:47-51`, contrato aditivo) y `session_controller.dart:53-69` evita el segundo viaje.
- `catalog_screen.dart:332`: pasar el aviso por `extra` para pintar ya y refrescar después. `conversation_controller.dart:106-125`: pintar antes de marcar leído. `conversation_screen.dart:121-126`: quitar el GET extra para la miniatura.
- Envío optimista con `clientId`, siguiendo el patrón de `saved_controller.dart:141-195`, sin esperar el sondeo (`conversation_controller.dart:142`).
- TTL de 60 s y sin duplicar peticiones al cambiar de pestaña (`catalog_controller.dart:40-79`, `app_router.dart:256-260`, `inbox_screen.dart:30-34`). `meta` compartido. Un error ya no borra la lista.
- `conversation_screen.dart:257-291,555`: `ListView.builder` y `setState` acotado. `catalog_controller.dart:23`: sin copia en cada acceso. JSON grande con `compute`.
- Splash nativo con logo. QA con `--target-platform android-arm64` (`distribute-android.yml:110`), si los cinco teléfonos son arm64.

**Web**
- Caché en memoria con revalidación y `savedPosition` (`useMarketplace.ts:33-36`, `router/index.ts:139`). Quitar `:key="route.path"` donde remonta el chat (`App.vue:14`).
- `ListingView.vue:71,80,165`: mostrar el aviso sin esperar al vendedor. Favoritos y mensajes optimistas. Skeletons en lugar de «Cargando…».

## Corte E · Sondeo y SQL

- **Chat:** `GET /conversations/{id}?include_messages=false` con ETag derivado de `last_activity_at` y 304. Pasa de 2 peticiones y 9–11 SQL a 1 petición y 2 SQL en el caso común; solo si cambió se piden mensajes.
- **Intervalos adaptativos** de 5, 15 y 30 s según actividad, en móvil y web. La web se pausa con la pestaña oculta (`useConversation.ts:75-80`).
- `POST …/messages?return=message`: no devolver hasta 200 mensajes.
- **SQL, según el `EXPLAIN` del banco:** `UNION` de comprador y vendedor en `NotificationRepository.java:62-68` y en la bandeja (`ConversationQueryRepository.java:50-63`); índice `listings(status,created_at DESC,id DESC)`; `COUNT` del catálogo solo donde se use.

## Corte F · Binario nativo (con prueba previa)

Es la mayor mejora posible del despertar y elimina el calentamiento de la JVM en cada reinicio. Se prueba con criterios de salida claros.

1. Requisito: Corte B terminado, que ya retira ImageIO.
2. Volver decisiones de ejecución las hoy resueltas con `@ConditionalOnProperty` (`HttpMailConfiguration`, `LogOtpMailer`, `SmtpOtpMailer`, `R2MediaStorage`, `LocalMediaStorage`, `HostedWebConfiguration`), porque en nativo quedan fijas al compilar y staging debe usar el mismo binario.
3. Cambiar el SDK de AWS por un cliente SigV4 pequeño con `java.net.http` (solo PUT, GET y DELETE): reduce memoria de compilación y tamaño.
4. Perfil Maven `native` con GraalVM 25 y `-march=compatibility`. Se compila en Actions solo al preparar un candidato para staging (runner privado: 2 vCPU, 8 GB).
5. El binario se publica como asset de Release por SHA. `Dockerfile` y `Dockerfile.staging` lo descargan con `--mount=type=secret`, igual que `scripts/fetch_web_source.mjs`, y `release_control.py` sigue desplegando por commit.

**Criterios de salida:** compila en menos de 20 min; `smoke.py`, `smoke_mvp.py` y Playwright pasan contra el binario; arranca en menos de 15 s en el banco. **Si falla:** se queda la caché AOT de JDK 25 del Corte A. El desarrollo local y las pruebas siguen en JVM.

## Corte G · Peso de web y landing

- **Web:** rutas perezosas (`router/index.ts:6-15`); sustituir PrimeVue por componentes propios de `Button`, `Dialog`, `InputText` y `Textarea` (quita Aura, PrimeVue y primeicons, unos 270 KB sin comprimir); cargar inglés bajo demanda y precompilar i18n. Meta: JS de `/acceso` de 171 KB a menos de 90 KB en brotli.
- **Landing** (requiere OK, publica al instante): hero en AVIF/WebP con `srcset` y `fetchpriority`, fuentes propias con `preload`, `app-home` más pequeño.

## Corte H · Cierre

Actualizar README, `docs/release-runbook.md`, `docs/staging-bootstrap.md`, `deploy/*.yaml` y el informe (`report-UPC/README.md:6188`, evidencia de M-05 sin cambiar el veredicto salvo que los datos lo justifiquen). Actualizar memoria.

## Entregas

1. **Staging tras la QA (9):** Cortes A y parte de B en la API (compatible con la QA instalada).
2. **QA (10):** B, C y D en móvil, con OK de Luis.
3. **QA (11):** E y F, si cambian el móvil, con OK de Luis.
4. **Producción:** todo junto, con respaldo previo y OK de Luis.

## Reutilizar

`clientId` y `?after=` de mensajes; `include_messages=false`; `SavedController` como patrón optimista; `StudentRateLimiter`; las tareas de `OperationScheduler`; `scripts/smoke.py`, `smoke_mvp.py` y `tool/api_smoke.dart`; `fetch_web_source.mjs` con secreto de build; `release_control.py` para desplegar por commit.

## Verificación

- **Cada corte:** `./mvnw verify` con JDK 21, `check_contract.py`, smokes, `flutter analyze`, `flutter test`, `npm test`, Playwright. Repetir `perf_bench.py` y comparar en `docs/rendimiento.md`.
- **Teléfono (Samsung por USB, en perfil o QA firmada, nunca debug):** abrir con servidor despierto y dormido; entrar; recorrer el catálogo con fotos sintéticas de 12 MP; publicar cinco; abrir chat y enviar; reabrir en modo avión.
- **Fotos:** `curl -I` a `media` da `cf-cache-status: HIT` e `immutable`; un comprobante no existe en el bucket público; pruebas del `JpegSanitizer` con EXIF, datos tras EOI, dimensiones forjadas y archivo truncado.
- **DNS:** comparar cada registro antes y después; dominio verificado en Resend; `api` y `app` vivos; una entrega real de correo, con OK de Luis.
- **Despertar:** pausar el ping 20 min en staging y medir, con los registros de Render.
- **Cuotas, semanal:** Render (horas y ancho de banda), Neon (CU-horas), R2 (operaciones), Actions (minutos).

## Riesgos

| Riesgo | Mitigación |
|---|---|
| Se agotan los minutos de Actions y se bloquean los despliegues | Corte 0 primero; compilación nativa solo en candidatos |
| La QA (9) publica fotos reales y agota los 5 GB de Render antes del Corte B | Revisar el panel hoy y pedir pocas fotos a los verificadores |
| Se pierde un registro al mover el DNS y falla el correo de producción | Copia manual, comparación por registro; reversible |
| JPEG malformado llega a los decodificadores | Aceptado por Luis; `nosniff`, tipo fijo, límites |
| El binario nativo no compila o falla en ejecución | Prueba previa con criterios; caché AOT como salida |
| Una cuenta aún en coste 12 tarda unos 2 s y una inexistente unos 0,5 s, lo que revela qué correos tienen cuenta | Se corrige sola al entrar; hay pocas cuentas y sigue el límite por IP. Riesgo residual a aceptar |
| `thumb` y `full` pueden ser fotos distintas si alguien altera el cliente | Riesgo bajo; tenerlo en cuenta en la moderación (M-02) |
| Render puede reiniciar o desaconsejar los pings | Cliente preparado para el despertar (Corte C) |

## Fuera de este plan

Push con FCM (M-06, reduciría el sondeo), Cronet (HTTP/3), endpoint de arranque único y catálogo servido desde el borde: solo si la medición lo pide. Cloud Run daría 10 veces más CPU gratis, pero exige cuenta de facturación con tarjeta y puede cobrar excedentes: queda como palanca futura si Luis reabre el tema.
