# Entrega verificable y operación de UPC-X

Contrato objetivo 0.10.0. La configuración y el estado de las dependencias cloud se mantienen en [staging-bootstrap.md](staging-bootstrap.md). Este runbook conserva el procedimiento de entrega, distribución y recuperación; no acredita una aceptación humana ni una promoción de producción.

## Entornos y datos

| Entorno | API / web | Persistencia / correo | Uso |
|---|---|---|---|
| CI | Runner aislado, `localhost:8080` / `127.0.0.1:4200` | PostgreSQL 17 y Mailpit descartables; medios locales | Pruebas sintéticas, sin secretos cloud |
| Staging | Una URL HTTPS gratuita asignada a `upcx-staging`; web en `/`, API en `/api` | Base y rol Neon separados, bucket privado `upcx-media-staging`; el correo queda en el log | Validación del candidato, Android QA e entrevistas consentidas |
| Producción | `https://api.upcx.tech` / `https://app.upcx.tech` | Neon y R2 de producción; Resend | Solo candidato probado y promovido |

El hostname staging aún no se ha asignado; no se deduce del nombre del servicio. Staging usa un solo contenedor Free con web compilada y API, sin dominios personalizados ni sitio estático extra; ambas comparten el arranque en frío. `deploy/render.staging.yaml` crea recursos nuevos solo si se importa expresamente; el archivo de producción es una referencia para adoptar servicios existentes, no una segunda pila. Usar bases y claves limitadas por entorno; no copiar cuentas, conversaciones o comprobantes reales a staging. Conservar R2 privado y la API como único acceso a comprobantes.

La web estática genera `dist/config.json` mediante `scripts/write-runtime-config.mjs` con `UPCX_API_ORIGIN`. Render reescribe rutas SPA a `/index.html` y evita cachear la configuración. En producción la web usa `credentials: include` hacia la API del mismo sitio `upcx.tech`, sin depender de un proxy `/api` del hosting. CORS debe listar el origen exacto de la app y `https://upc-x.github.io` para el soporte de la landing. Las cookies no necesitan extenderse a la landing: el soporte de visitantes omite credenciales.

## Configuración previa del titular

1. Integrar y publicar los cambios en los tres repositorios; registrar los SHA completos de 40 caracteres. No se pueden verificar en GitHub cambios que solo existen en el equipo local.
2. Configurar `REPOS_READ_TOKEN` en `upcx-api`: lectura de contenidos y Actions limitada a `upcx-web` y `upcx-mobile`, con caducidad. No usar un token personal de acceso general. Si la organización dispone de GitHub App, sustituirlo por un token de instalación con `contents:read` y `actions:read`.
3. Preparar staging con el Blueprint de un servicio, HTTPS de Render y sus secretos Neon/R2/Resend. El grupo de acceso de build se prepara desde el mismo workflow, con candidato validado y `prepare_build_access=true`; después se importa el Blueprint y se promueve con esa opción desactivada. Mantener `autoDeployTrigger: off`.
4. Usar **secrets y variables del repositorio**, compatibles con GitHub Free privado. Crear secrets `STAGING_RENDER_API_KEY` y `PRODUCTION_RENDER_API_KEY`; variables `STAGING_RENDER_WORKSPACE_ID`, `STAGING_RENDER_SERVICE_ID` y las cuatro variables productivas `PRODUCTION_RENDER_API_SERVICE_ID`, `PRODUCTION_RENDER_WEB_SERVICE_ID`, `PRODUCTION_API_ORIGIN`, `PRODUCTION_WEB_ORIGIN`. Los IDs apuntan al entorno correspondiente. El único nombre staging esperado es `upcx-staging`, y los productivos son `upcx-api`/`upcx-web`; el controlador los verifica además del repositorio. Si los servicios existentes tienen otro nombre, reconciliar su configuración explícitamente antes de adoptar el procedimiento. Los dispatch de promoción/distribución se limitan a `main`. `deploy.yml` puede promover automáticamente a staging un candidato exitoso de `main` mediante `workflow_run`, únicamente si el titular configura la variable de repositorio `STAGING_AUTO_DEPLOY_ENABLED=true`; se deja sin activar durante esta implementación. Limitar quién tiene escritura y puede activar workflows; registrar la revisión humana del corte y su aceptación por separado. No se presupone protección de rama o revisores obligatorios disponibles en el plan.
5. Al adoptar producción, mapear los servicios existentes y desactivar autodeploy tanto en el servicio como en su Blueprint de origen. El controlador rechaza `autoDeploy != no`, porque un push podría sustituir el candidato probado. El archivo de producción propuesto incluye esta configuración; no se ha aplicado al entorno vivo.
6. GitHub Free privado no incluye environments ni sus secrets; los required reviewers tampoco se presuponen. Este procedimiento no usa `environment:` y no obliga a contratar Pro/Team. Si en el futuro el plan permite protecciones adicionales, se pueden añadir sin sustituir los gates de procedencia. Revisar minutos/almacenamiento incluidos de Actions y no habilitar facturación automática para la validación.
7. Registrar contactos responsables de despliegue, incidentes, DNS, datos y firma. Guardar credenciales en los gestores de secretos; nunca en capturas, issues, CSV, README o notas de la versión.

## Candidato, staging y promoción

### Comprobación previa de accesos

`Read-only cloud preflight` (`cloud-preflight.yml`) comprueba los secretos guardados mediante cuatro GET autenticados: archivos conocidos de `upcx-web` y `upcx-mobile`, y los dos IDs Render de producción ya registrados. Solo consulta metadatos de los servicios; omite cuerpos remotos, archivos, credenciales y configuración de entorno en sus logs. Rechaza redirecciones autenticadas y no utiliza WIF, crea recursos, sube artefactos ni despliega. En PR se ejecuta únicamente para cambios en sus propios archivos y ramas del mismo repositorio; `workflow_dispatch` estará disponible después de integrar el archivo en la rama por defecto. El aviso de autodeploy activo no modifica ese ajuste ni acredita que staging esté preparado.

### Entrega del candidato

1. Ejecutar **Verified release candidate** (`integration.yml`) en `upcx-api`, indicando `api_sha`, `web_sha` y `mobile_sha` completos. El runner comprueba entradas inmutables, obtiene los tres repositorios y ejecuta API `verify`/contrato/smokes, checks/build web y exclusión de previews, análisis/pruebas/build QA móvil, smoke Dart y Playwright real en escritorio y viewport móvil.
2. Solo al pasar todos los pasos se publica `candidate/candidate.json`: repositorios, SHA, versión de contrato, digest, run ID y run attempt. Candidato y recibos duran 30 días; los reportes auxiliares seleccionados duran siete días. El handoff sintético se crea en `RUNNER_TEMP`, no se publica y se elimina al finalizar.
3. Staging puede seguir dos caminos equivalentes de procedencia: ejecutar **Promote verified candidate** (`deploy.yml`) desde `main` con el run ID anterior y `environment=staging`, o habilitar `STAGING_AUTO_DEPLOY_ENABLED=true` para que `workflow_run` lo active automáticamente al concluir exitosamente **Verified release candidate** en `main`. El camino automático ignora fallos, otras ramas y ejecuciones que no sean dispatch del integrador; producción nunca se selecciona desde ese evento. El controlador se obtiene de `main` y no ejecuta código procedente del artefacto, que solo se interpreta como JSON validado. El gate consulta GitHub: debe ser un `workflow_dispatch` exitoso de `integration.yml` del repositorio correcto, con artefacto del último intento exitoso. No acepta solamente un JSON suministrado por el operador.
4. En staging, el controlador exige Free, autodeploy Off y ningún dominio personalizado; fija el SHA web y el origen CORS, despliega el SHA API con `deploy/Dockerfile.staging`, espera `live` y consulta readiness, `/config.json` same-origin y `/release.json` con los dos SHA. Solo entonces publica `staging-receipt/receipt.json` schema 2 con layout `single-service`, origen real y un deploy `app`. La preparación de acceso de build no produce este recibo.
5. Validar el recorrido en navegador y teléfono; registrar el corte y la revisión/aceptación humana en la matriz de evidencia. El recibo staging acredita despliegue y checks técnicos, no una auditoría UX ni aprobación de un usuario. Producción conserva hosts separados: verificar también sus cookies/CORS/DNS antes de aceptar la entrega; staging no prueba esa topología. Antes de la promoción, completar respaldo/restauración y revisar los cambios Flyway. Los cambios de esquema deben permitir que el artefacto anterior siga funcionando mientras se recupera el servicio.
6. Ejecutar el mismo workflow con `environment=production`, el mismo candidate run ID y el staging run ID. El gate exige un recibo staging de un único servicio, exitoso de `deploy.yml` (dispatch o workflow_run) con el mismo digest y los mismos tres SHA. La API y la web se despliegan por los SHA probados; producción no toma automáticamente lo último de `main`.

En producción el despliegue es secuencial API → web; si la web falla, el proceso no marca la entrega como completada. Detener la promoción, registrar el estado parcial y recuperar según el procedimiento siguiente. El proceso no asegura atomicidad entre proveedores. La landing conserva GitHub Pages; registrar y revisar su SHA aparte antes de publicar cambios de contenido/soporte.

## Android QA y Firebase App Distribution

La variante `qa` usa package `pe.edu.upc.upcx_mobile.qa`, nombre `UPC-X QA` y API HTTPS de staging; `prod` conserva el package de producción. La clave de firma debe ser estable para que Android permita actualizar instalaciones previas. El titular custodia la clave y su respaldo. App Distribution acepta APK firmado; no requiere publicar en Google Play ni incorporar SDK de Firebase al cliente para esta función.

1. Crear proyecto Firebase Spark y registrar exactamente el package QA. Crear un grupo con testers que hayan consentido la invitación; no incluir correos en Git. La automatización no crea ni invita grupos por sí sola, pero distribuir a un grupo existente notifica a sus integrantes: no ejecutar hasta acordar esa distribución.
2. Crear una service account con rol **Firebase App Distribution Admin**. Configurar Workload Identity Federation desde GitHub: issuer de Actions y condición limitada al repositorio `UPC-X/upcx-api`, ref `refs/heads/main` y claim `workflow_ref` igual a `UPC-X/upcx-api/.github/workflows/distribute-android.yml@refs/heads/main`, permitiendo impersonar únicamente esa cuenta. Al no usar GitHub environments, el `sub` de referencia es `repo:UPC-X/upcx-api:ref:refs/heads/main`. Verificar los claims en la configuración del proveedor sin imprimir el JWT en logs. No configurar una confianza abierta a cualquier repositorio. No es necesario generar una clave JSON duradera.
3. Configurar variables del repositorio: `QA_GCP_WORKLOAD_IDENTITY_PROVIDER`, `QA_FIREBASE_SERVICE_ACCOUNT`, `QA_FIREBASE_APP_ID`, `QA_FIREBASE_TESTER_GROUP`, `QA_API_ORIGIN` igual al origen HTTPS real del recibo staging. Secrets de repositorio: `REPOS_READ_TOKEN`, `QA_UPCX_KEYSTORE_BASE64`, `QA_UPCX_KEYSTORE_PASSWORD`, `QA_UPCX_KEY_ALIAS`, `QA_UPCX_KEY_PASSWORD`. El workflow materializa las cuatro variables `UPCX_KEYSTORE_*` esperadas por Gradle solamente durante el build. Base64 solo transporta el archivo; la protección la proporciona el almacén de secretos.
4. Ejecutar `distribute-android.yml` con candidate run ID y staging run ID exitosos. El gate comprueba el mismo corte. Se obtiene el SHA móvil sellado, se compila QA release firmado con build number creciente y se distribuye mediante Firebase CLI 15.34.1 autenticada por ADC/WIF. El archivo de clave temporal se elimina incluso si falla. `notify_testers` está apagado por defecto: el APK firmado queda como artefacto privado durante un día, sin avisar a nadie, para instalarlo por USB y recorrerlo. Solo con `notify_testers=true` se envía al grupo, y cada envío manda un correo a todas las personas del grupo.
5. Guardar en evidencia el enlace de experiencia del tester (`testing_uri`), versión/build/SHA, package, dispositivo, aceptación, descarga e instalación. No usar como enlace documental el `binary_download_uri`, que caduca en una hora. Los builds duran 150 días y las invitaciones 30 días.

Firebase `upc-x-4aaaa`, su App ID, las variables WIF, los cuatro secretos de firma QA y el alias `upcx-qa-testers` ya están registrados en Actions. El panel confirmó el 27/10/2026 plan Spark, aplicación QA, grupo con un verificador y ninguna versión distribuida. La firma local permanece en `.release-secrets/`, excluida de Git y del contexto Docker; el titular debe custodiar su respaldo. Falta verificar WIF desde el workflow de `main`, consentimiento de testers y la instalación real. Un APK debug de CI no acredita distribución ni uso remoto.

### Configurar o reparar la identidad QA

El script [firebase_wif_setup.py](../scripts/firebase_wif_setup.py) prepara únicamente la identidad de distribución, restringida al repositorio, `main` y workflow correspondiente. Desde [Cloud Shell del proyecto](https://console.cloud.google.com/cloudshell/editor?project=upc-x-4aaaa), subir el script y revisar `python3 firebase_wif_setup.py`; aplicar como titular con `python3 firebase_wif_setup.py --apply` y registrar las dos variables no secretas impresas. El script no genera una clave JSON de cuenta de servicio, activa facturación ni invita testers. No es necesario repetirlo si la identidad actual ya valida correctamente.

## Monitoreo, alertas y notificación

Render proporciona CPU/RAM, volumen de solicitudes y logs; algunas funciones, incluidos percentiles de latencia, requieren workspace Pro. Este corte gratuito mide latencia con pruebas controladas y distingue arranque en frío de operación activa. Los logs correlacionan `X-Request-Id`; no capturar cuerpos de mensajes, correos, tokens ni comprobantes.

| Señal | Componente / acción | Evidencia necesaria |
|---|---|---|
| Fallo de build/deploy o proceso unhealthy | Render Notifications → email del responsable | Evento, hora, recepción, diagnóstico y recuperación en staging |
| Fallo de pruebas / integración / promoción | Estado Actions y avisos de fallos del responsable que activa el workflow | Enlace al run y aviso recibido |
| RAM, CPU, volumen HTTP | Panel nativo Render durante sesión de uso | Captura sin secretos y periodo observado |
| Dependencias / configuración | Readiness y config.json después de desplegar; comprobación manual en sesión real | Recibo y resultado del recorrido |
| Problema comunicado por tester | Ticket/hallazgo con código y versión | Registro, prioridad, cambio y repetición del caso |

Render → Integrations → Notifications ya muestra Email y **Only failure notifications**, comprobado en el panel el 27/10/2026 sin modificarlo. Comprobar avisos Actions, destinatario y recepción real. El email de Render no cubre éxitos ni recuperaciones; esos eventos requieren Slack si se desea ese canal. No se ha enviado ninguna notificación de prueba durante esta implementación.

Un proceso vivo puede perder conexión con Neon: liveness no sustituye readiness ni garantiza alertas de dependencia. No hay alertas automáticas por SLO de errores/latencia ni observación continua de negocio en este corte. Si se necesitan, incorporar telemetría push con reglas y un ensayo verificable antes de afirmarlo en el informe.

Render Free duerme tras 15 minutos sin tráfico y cualquier HTTP entrante puede despertarlo; el workspace comparte 750 horas mensuales. Neon también puede suspender cómputo inactivo. Los chats consultan con la app en primer plano: cerrar sesiones de prueba cuando terminan. El único ping programado es el de cron-job.org descrito al final de este documento, con horario y presupuesto de horas. No usar monitores permanentes de ambos servicios. Conservar mantenimiento al arrancar para recuperar lo pendiente durante suspensión.

Ensayo pendiente: activar avisos, provocar un fallo controlado exclusivamente en staging, observar su notificación, corregir, registrar recuperación y restaurar configuración original. Un test de proveedor simulado valida el controlador; no acredita entrega real del email.

## Respaldo, rollback y recuperación

Antes de cada migración, el titular registra versión, SHA, migraciones pendientes, hora y responsable. Crear rama/snapshot Neon según la cuota disponible y un `pg_dump` cifrado fuera del repositorio. No asumir que la ventana gratuita de recuperación equivale a un respaldo permanente. Para libpq usar un servicio y archivo de contraseñas protegidos fuera de Git, sin imprimir la URL con contraseña:

```sh
pg_dump --dbname=service=upcx-production --format=custom --file=/ruta/privada/upcx-pre-release.dump
pg_restore --list /ruta/privada/upcx-pre-release.dump
pg_restore --no-owner --dbname=service=upcx-restore-test /ruta/privada/upcx-pre-release.dump
```

`upcx-restore-test` debe ser una base nueva, aislada y vacía, nunca producción. Comprobar Flyway, conteos, permisos, un acuerdo sintético y acceso de medios en esa restauración. El respaldo PostgreSQL no incluye objetos R2: conservar copia/versiones de objetos y referencias de la misma ventana, sin publicar comprobantes. Registrar ubicación privada, checksum, tiempo de recuperación y fecha de eliminación acordada.

Si falla API/web: detener promociones y nuevos cambios, conservar IDs de despliegue, SHA, migración y `X-Request-Id`. Elegir el último corte verificado compatible con el esquema y volver a desplegarlo por SHA (Render conserva un número limitado de artefactos). Un rollback del contenedor no revierte Flyway. Preferir corrección compatible hacia delante; restaurar datos solo tras evaluar escrituras posteriores y contar con autorización explícita del titular. No ejecutar SQL destructivo para deshacer una migración automáticamente.

Completar una vez el ensayo de restauración/recuperación en staging y registrar evidencia. Aún no se ha realizado un respaldo, restauración ni rollback cloud como parte de este trabajo.

## Fuentes de operación

- [Render Free](https://render.com/docs/free), [Blueprint](https://render.com/docs/blueprint-spec), [despliegues por commit](https://render.com/docs/deploys), [API Trigger deploy](https://api-docs.render.com/reference/create-deploy).
- [Notificaciones Render](https://render.com/docs/notifications), [métricas](https://render.com/docs/service-metrics), [notificaciones Actions](https://docs.github.com/en/subscriptions-and-notifications/how-tos/managing-github-actions-notifications).
- [Firebase APK y testers](https://firebase.google.com/docs/app-distribution/android/distribute-cli), [planes](https://firebase.google.com/docs/projects/billing/firebase-pricing-plans), [ADC con service account](https://firebase.google.com/docs/app-distribution/authenticate-service-account), [autenticación WIF desde Actions](https://github.com/google-github-actions/auth).
- [Disponibilidad de GitHub environments y protección por plan](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments), [claims OIDC](https://docs.github.com/en/actions/reference/security/oidc).
- [Neon planes y recuperación](https://neon.com/docs/introduction/plans). Comprobar cuotas actuales en las cuentas antes de crear recursos; el procedimiento no habilita facturación.

El guard de procedencia exige que las ejecuciones fuente de integración y staging provengan de `main`, además de repositorio, ruta, evento, intento y conclusión correctos. Un artefacto de un workflow modificado en otra rama no autoriza promoción.


## Cuota de artefactos de Actions

Candidato y recibos son obligatorios y duran treinta días. Si la cuota impide guardarlos y descargarlos, la promoción permanece bloqueada. Los reportes auxiliares duran siete días; el APK debug de CI ya no se publica. Que esos archivos auxiliares no puedan subirse no evita ejecutar los checks ni convierte una corrida sin candidato en una entrega aprobada.

El 27/10/2026 se verificaron los presupuestos de Actions en cero con bloqueo de uso adicional. El CI de `main` aún rechazó cargas por cuota; el titular eligió mantener US$0 y esperar al reinicio del ciclo el 1/11/2026. Comprobar después una carga real antes de declarar resuelto el bloqueo. Reducir retención o borrar reportes no elimina el consumo ya acumulado. No modificar el presupuesto ni relajar los gates para continuar.

El respaldo local de la limpieza de reportes de octubre se eliminó el 1/11/2026 por decisión del titular. Preservar ejecuciones, logs, candidatos y recibos. Ver [facturación de Actions](https://docs.github.com/en/billing/concepts/product-billing/github-actions).

## Optimización 0.10.0 preparada, sin promoción

La implementación y las mediciones locales están en [rendimiento.md](rendimiento.md); el plan está en [efficiency-plan.md](efficiency-plan.md). Cada despliegue, promoción de `main` y envío de Firebase sigue requiriendo el OK del titular.

El integrador consulta CI exitosa de **cada SHA exacto** mediante la API de Actions, en lugar de repetir las suites y la compilación Android. Conserva build de staging, smokes HTTP Python/Dart y Playwright contra el mismo contenedor. El token necesita `Actions: read` además de `Contents: read` en web y móvil; ampliar sus permisos corresponde al titular. Si un commit solo cambia Markdown y CI se omitió, ejecutar manualmente `ci.yml` en main/develop para ese SHA antes del candidato. El verificador acepta push o workflow_dispatch exitosos, nunca un SHA aproximado ni un pull_request con otro merge SHA.

Para fotos públicas, preparar Cloudflare Free, copiar todos los registros (incluido correo), conservar api/app solo DNS y verificar Resend antes y después del cambio de nameservers. Crear buckets separados `upcx-public` y `upcx-public-staging`, con dominios propios. Ampliar la clave S3 solo a los buckets necesarios; preparar `R2_PUBLIC_BUCKET` y `MEDIA_URL` por entorno en API; aplicarlas al reiniciar después de migrar las fotos: con `MEDIA_URL`, la API redirige sin leer la base, así que una foto sin migrar quedaría como 404. `R2_BUCKET` conserva los comprobantes privados. Configurar también, porque `MEDIA_URL` no arranca sin ellos, `CLOUDFLARE_ZONE_ID` y un `CLOUDFLARE_PURGE_TOKEN` limitado a purgar esa zona.

La migración de objetos se prepara con `python scripts/migrate_public_media.py --help` y `scripts/requirements-media.txt`. El modo predeterminado solo inspecciona; `--apply --api-stopped` exige una ventana sin API ni eliminación de cuentas. Copia únicamente fotos de avisos, comprueba los objetos y mantiene los originales. **Activar mediaBase en config.json de web y MEDIA_URL en Flutter únicamente después de migrar todas las fotos legacy**. Hasta entonces ambos clientes usan la API, que distingue claves antiguas y nuevas. Este último paso es parte de la activación: sin él las fotos siguen pasando por la API y esperan su despertar. En producción la web toma `UPCX_MEDIA_ORIGIN` de `upcx-web`; en staging, `deploy/Dockerfile.staging` toma `MEDIA_URL` del servicio; la QA, la variable `QA_MEDIA_URL` del repositorio. Probar CDN HIT/immutable, variantes y eliminación/purga con datos sintéticos. Ningún comprobante debe existir en los buckets públicos.

cron-job.org llama a liveness cada diez minutos de 06:00 a 23:50 America/Lima. El de producción está activo desde el 3-nov-2026. Staging lleva el mismo horario solo durante una ventana de auditoría, con «El horario expira» activado: 18 h diarias de cada servicio superan las 750 h del mes si duran todo el mes. Antes de ampliar la ventana, leer las horas usadas en Render → Billing. Conservar el reintento del cliente porque el ping no garantiza disponibilidad.

Las opciones de `deploy/*.yaml` no se aplican solas a un servicio ya creado. Tras cambiar una, comparar la línea `Picked up JAVA_TOOL_OPTIONS` del log con el archivo: el 3-nov-2026 staging y producción arrancaban sin `TieredStopAtLevel`, `Xss` ni inicialización diferida, y por eso no se reprodujeron los tiempos del banco. Un cambio de variables exige desplegar otra vez el candidato con `deploy.yml`; «Manual Deploy» en Render toma la punta de `main`, no el candidato.

JVM usa Java 21, JAR extraído y CDS entrenado sin base ni secretos, en la misma etapa JRE que se ejecuta: entrenar en el JDK produce un archivo que la JVM rechaza en silencio, por lo que el build comprueba `-Xshare:on` y falla si no sirve. Flyway sigue activo en ejecución. El binario nativo no supera aún el requisito de alternar proveedores con el mismo artefacto: ver [native-evaluation.md](native-evaluation.md). No publicar ni descargar un supuesto binario sin superar sus gates.
