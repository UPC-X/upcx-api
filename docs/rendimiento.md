# Rendimiento y estado del plan de eficiencia

Trabajo del 3-nov-2026. El plan está en [efficiency-plan.md](efficiency-plan.md). Este documento separa resultados observados, cambios de código, operaciones pendientes y límites de cada medición.

## Código

| Corte | Resultado |
|---|---|
| 0 | Banco Docker reproducible con 0,1 CPU/512 MB, base aislada, 5001 avisos y 20000 mensajes. CI consulta éxito del SHA exacto; cachés y cancelación; reportes de integración solo ante fallo y dos días de retención. El ahorro de minutos Actions debe medirse después de integrar. |
| A | BCrypt 10 con rehash y dos trabajos concurrentes; validación fuera de transacción y comprobación posterior bajo bloqueo; un reintento de lectura/verificación si otro login rehizo el hash. OTP con coste 6; correo fuera de transacción y conexión; R2 perezoso; mantenimiento diferido; pool de 4 min; Tomcat 16/2; caché meta/CORS/fotos; JAR extraído y CDS entrenado sobre el JRE de ejecución, con un build que falla si la JVM rechaza el archivo. Un fallo de correo no consume la espera ni el cupo diario. |
| B | JPEG/PNG saneados sin rasterizar, variantes full/thumb, cuotas, carga fuera de bloqueos, compensación y carreras de eliminación/publicación cubiertas. Migrador de fotos preparado y probado con respuestas S3 simuladas. Clientes comprimen y suben anticipadamente dos fotos a la vez. Activación cloud pendiente. |
| C | GET con presupuesto de 150 s, aviso a los 4 s y precalentamiento compartido antes de escrituras; escrituras sin reintento automático. El ping con horario está en cron-job.org para producción desde el 3-nov-2026; el de staging solo se usa durante una ventana de auditoría. |
| D | Snapshots móviles separados por sesión/origen/idioma, sin mensajes ni comprobantes; apertura y navegación con contenido disponible, validación de sesión en fondo, TTL de 60 s y cambios optimistas. Web con caché en memoria y revalidación. Perfil incluido en login. |
| E | ETag/304 autorizado para detalle sin mensajes, estado completo y snapshot consistente; expiración actualiza actividad. Mensaje compacto optativo, clientId idempotente y sondeo adaptativo. El SQL medido no justifica cambiar OR por UNION ni retirar COUNT usado por los clientes. |
| F | Prueba AOT ejecutada y bloqueo de proveedores confirmado. Se conserva la alternativa JVM/CDS; no existe un binario nativo comprobado. Ver [evaluación](native-evaluation.md). |
| G | Rutas web diferidas, PrimeVue/Aura retirados, controles propios y fuente reducida de iconos. Acceso de 60,3 KiB Brotli comprobado, con inglés bajo demanda y catálogos precompilados. Landing con fuentes propias y hero/app-home en AVIF/WebP, pendientes de publicar. |
| H | README, runbook, bootstrap, documentos de rendimiento por cliente y nota del informe actualizados. M-05 conserva su veredicto hasta obtener evidencia física/staging. |

## Banco local: resultados comprobados

Cuatro ejecuciones de `scripts/perf_bench.py` con la misma siembra, PostgreSQL 17 local y cinco muestras por ruta. Docker limita solo la API a 0,1 CPU y 512 MB; no simula la latencia Lima–Ohio, R2 ni el procesador de Render, de modo que estas cifras sirven para comparar decisiones de código y no predicen el despertar real.

| Medida | JAR extraído, archivo rechazado | Más C1, pila de 512 K e inicialización diferida, archivo rechazado | Con el archivo válido, ejecución 1 | Con el archivo válido, ejecución 2 |
|---|---:|---:|---:|---:|
| Liveness 200 con esquema migrado | 145,43 s | 75,68 s | 46,65 s | 36,37 s |
| Primer login, antes de calentar esa ruta | 4,97 s | 3,04 s | 3,64 s | 1,82 s |
| Login, mediana de 5 | 1,80 s | 1,89 s | 1,30 s | 0,70 s |
| Login, máximo de 5 | 3,20 s | 2,10 s | 1,61 s | 0,70 s |
| auth/me, mediana de 5 | 0,30 s | 0,10 s | 0,19 s | 0,10 s |
| Catálogo 100, mediana de 5 | 1,00 s | 0,30 s | 0,28 s | 0,30 s |
| Catálogo 100, máximo de 5 | 1,70 s | 1,60 s | 1,20 s | 1,20 s |

Fuentes inspeccionables, con EXPLAIN ANALYZE/BUFFERS: [sin archivo](perf-jar-sin-archivo.json), [con flags y sin archivo](perf-flags-sin-archivo.json), [ejecución 1](perf-appcds-1.json) y [ejecución 2](perf-appcds-2.json).

**El archivo CDS de las dos primeras columnas no se estaba usando.** Se entrenaba en la etapa JDK y se ejecutaba en la JRE; con `-Xshare:auto` la JVM lo rechaza sin avisar (`-Xshare:on` respondía «static archive header checksum verification failed», con 8644 clases fuera del archivo). Ahora se entrena en la etapa final, y el build falla si `-Xshare:on` no acepta el archivo. Con la imagen corregida, un arranque del contexto sin base carga desde el archivo 9090 de 9747 clases y deja fuera 657; en ejecución real también quedan fuera las de Flyway, porque el entrenamiento no migra. Esas dos columnas miden por tanto el JAR extraído y los flags sin archivo; se conservan como referencia del ahorro.

**Metas del plan en este banco:** arranque JVM menor que 50 s (46,65 s y 36,37 s) y login menor que 1,5 s con servidor despierto (medianas 1,30 s y 0,70 s; un máximo de 1,61 s en la primera ejecución). Las dos ejecuciones difieren bastante, y durante la primera había otras herramientas activas en la computadora; conviene leer el orden de magnitud y no la cifra exacta. El primer login, 1,82 s y 3,64 s, sigue por encima de 1,5 s: carga clases y compila esa ruta por primera vez. Falta medir el despertar real en Render, y esa cifra es la que decide si la meta se cumple para un estudiante.

La subida del JPEG sintético de 12 MP (3240127 bytes) tomó 2,39 s y 1,99 s. Las dos primeras columnas usaron otro archivo sintético, de 4925530 bytes, y por eso no se comparan.

Reproducir en PowerShell con Docker Desktop activo:

```powershell
docker compose up -d db mailpit
docker build -t upcx-perf:local .
python scripts/perf_bench.py --image upcx-perf:local --photo RUTA_A_JPEG_SINTETICO --java-options '-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError -XX:TieredStopAtLevel=1 -Xss512k -Dspring.main.lazy-initialization=true' --output target/perf-local.json
```

El banco crea y borra su propia base y contenedor, no la base de desarrollo. Sin `--photo` usa un PNG de 1 px y lo etiqueta como no representativo. Un resultado nuevo lleva completed=true solo cuando terminó la subida; un archivo parcial no es una ejecución aprobada. `--allow-remote` habilita únicamente peticiones con cuenta sintética suministrada por el titular; nunca se siembran datos por esa opción. No ejecutar los recorridos de escritura contra producción.

La extracción y CDS siguen la [documentación de Spring](https://docs.spring.io/spring-boot/3.5/reference/packaging/class-data-sharing.html). La comprobación de Actions usa identidad del repositorio, workflow, evento permitido y head_sha exacto, como permite la [API oficial](https://docs.github.com/en/rest/actions/workflow-runs). Requiere ampliar el token limitado a Actions:read en web/móvil; no se cambió ningún secreto.

## Validación local

- Java 21: 299 pruebas de unidad, integración y aceptación aprobadas. `verify` completo, con cobertura, SpotBugs/FindSecBugs y PMD/CPD, terminó con salida 0 en un contenedor Linux Temurin 21 y PostgreSQL aislado, porque SpotBugs tumba la JVM en la computadora Windows donde se trabajó. No se desactivó ningún análisis para ese resultado.
- Contrato 0.10.0: 57 operaciones, consistentes con Bruno. `smoke.py` y `smoke_mvp.py` aprobaron con validación de respuestas contra el contrato, y `tool/api_smoke.dart` aprobó contra la misma API local.
- Python: 30 pruebas de scripts aprobadas, incluidas 11 del migrador. No se ejecutó contra R2 ni Neon remotos.
- Móvil: 307 pruebas, analyzer y formato correctos.
- Web: 404 pruebas unitarias, build, exclusión de previews y presupuesto de bundle; 234 pruebas de navegador con datos simulados contra el bundle de producción y 12 de preview en desarrollo. Los 18 flujos HTTP reales se comprobaron contra una API local que sirve el mismo bundle, como en CI: 17 aprobaron en la pasada completa y el otro al repetirlo solo, sin que se conservara la causa de su primer fallo. En la computadora usada, el navegador de pruebas sufre caídas nativas de vez en cuando; una repetición en serie quedó invalidada por una de ellas. La corrida de integración debe confirmarlos antes de desplegar.
- Landing: 4 pruebas del formulario de soporte y sintaxis de sus scripts comprobadas. Publicada el 3-nov-2026.

El orden para desplegar y para activar la URL directa de fotos está en el [runbook](release-runbook.md). Los comprobantes permanecen privados.

## Resultados en staging

3 de noviembre de 2026, Render Free y Neon, con datos sintéticos. Candidato en 11 min frente a 27.

| Medida | Resultado | Meta |
|---|---:|---:|
| Despertar tras 21 min sin tráfico, sin las opciones de la JVM | 94,38 s (antes 124 s) | Menos de 50 s: no cumple |
| Despertar tras 23 min sin tráfico, con las opciones de la JVM, una medición | 36,35 s | Menos de 50 s: cumple |
| Despertar tras 16 min sin tráfico, abriendo la app, una medición | Spring a 36,3 s; respuesta en la app antes de 40,5 s | Menos de 50 s: cumple |
| Login con cuenta inexistente, servidor despierto | 0,65–0,95 s | Menos de 1,5 s |
| Primer login tras despertar, cuenta inexistente | 2,23 s (antes 2,65 s) | Sin meta propia |
| Foto por `media-staging` | `MISS` y luego `HIT`, `immutable` | `HIT` |

Se migraron 18 fotos (36 variantes) y ningún comprobante quedó en el bucket público. Las claves sin extensión requieren una regla de caché en Cloudflare, y `curl -I` no sirve para comprobarla: responde `DYNAMIC`. Guardar variables y reanudar el servicio en Render no las aplicó; hubo que volver a desplegar el candidato. Sin probar: purga al eliminar una cuenta.

En un teléfono con la QA (10), el catálogo abrió desde disco en modo avión real. El botón Publicar se usó en dos publicaciones, sin cronometrar.

**Recorrido final, 4 de noviembre, en ese teléfono con la compilación privada QA (12):** se guardó un aviso, se cerró la app y se abrió 16 minutos después, con el servidor ya apagado según el registro de Render. Arranque en frío de 166 ms. El catálogo con sus fotos estaba en una captura terminada 1,39 s después de abrir, y el aviso de despertar en otra terminada a los 5,3 s. Un aviso que no se había abierto mostró sus datos y su foto mientras la API despertaba. El aviso guardado aparece sin marcar hasta que responde la API, porque esa copia es anterior al cambio.

Con la QA (11), tras pausar un aviso y cambiar de idioma, esa apertura había mostrado tarjetas vacías: un cambio confirmado borraba la copia del catálogo y volver al español no la creaba de nuevo. Lo corrige [upcx-mobile#34](https://github.com/UPC-X/upcx-mobile/pull/34). Es una sola medición en un teléfono; no se repitió con TalkBack ni en modo avión.

La QA (13), enviada a los verificadores el 4 de noviembre (run 41783257956), es esa misma app, `ba5c94a`, del candidato 41774441986, desplegado en staging (41775567647). Producción sigue con el candidato 41755710498: entre ambos, API y web solo cambian en documentación y flujos de CI.

**Por qué mejoró el despertar:** los servicios de Render ya existían y conservaban una versión anterior de `JAVA_TOOL_OPTIONS`, sin `TieredStopAtLevel=1`, `Xss512k` ni inicialización diferida. Los archivos `deploy/*.yaml` no se aplican solos a un servicio creado. Con las opciones, Spring pasó de unos 60 s a 26,5 s en el despertar de staging y a 27,6 s en el despliegue de producción. Es una sola medición de despertar: la CPU compartida de Render puede variar.

Las fotos tampoco se servían directas: la QA se compilaba sin `MEDIA_URL` y las dos webs no tenían `mediaBase`, así que cada foto pasaba por la API y esperaba su despertar. Corregido en `distribute-android.yml`, `deploy/Dockerfile.staging` y las variables de `upcx-web`.

## Producción

3 de noviembre de 2026, con respaldo Neon `backup-production-20261103` y OK del titular. El migrador necesita una columna de V15, así que el orden real fue desplegar, parar la API y migrar: 3 fotos y 6 variantes en `upcx-public`, sin comprobantes. Después se activaron `MEDIA_URL` y el candidato 41755710498.

| Comprobación | Resultado |
|---|---|
| Esquema | V19, sin migraciones pendientes |
| Foto por `media` | 302 desde la API; `MISS` y luego `HIT`, `immutable` |
| Arranque de Spring con las opciones | 27,6 s, antes 64 s |
| Login con cuenta inexistente, servidor recién desplegado | 1,32–2,72 s |
| Web `/assets` | `immutable`; `config.json` con `no-store` y `mediaBase` |
| Cabeceras de la web | HSTS, `X-Frame-Options` y `Referrer-Policy` |

Sin comprobar en producción: entrega real de correo tras mover el DNS y una sesión completa, porque en producción no se hacen pruebas con datos. Pendientes en cualquier entorno: revisión de los verificadores, purga real de una foto eliminada y las metas de la QA en otros teléfonos. M-05 sigue abierto por el cupo de correo y el servidor gratuito, que aún tarda en despertar fuera del horario del ping.
