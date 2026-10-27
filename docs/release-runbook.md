# Entrega verificable y operación de UPC-X

Corte de trabajo: 26/10/2026, contrato objetivo 0.8.0. El incremento está publicado en PRs de borrador y sus checks funcionales de CI pasaron. Los secretos de firma QA, lectura de repositorios y acceso Render están registrados en GitHub; también las variables Firebase/WIF y el alias de testers `upcx-qa-testers`. El preflight verificó lectura GitHub y acceso Render; el intento 2 confirmó autodeploy Off en ambos servicios productivos, que siguen activos. No se han creado servicios cloud, distribuido builds ni promovido producción durante este trabajo. Esta feature reconcilia `render.yaml` con autodeploy Off. La adopción requiere preparar [las dependencias y el arranque de staging](staging-bootstrap.md), integrar el código y ejecutar las comprobaciones aquí indicadas.

## Entornos y datos

| Entorno | API / web | Persistencia / correo | Uso |
|---|---|---|---|
| CI | Runner aislado, `localhost:8080` / `127.0.0.1:4200` | PostgreSQL 17 y Mailpit descartables; medios locales | Pruebas sintéticas, sin secretos cloud |
| Staging | `https://api-staging.upcx.tech` / `https://app-staging.upcx.tech` | Base y rol Neon separados, bucket privado `upcx-media-staging`, Resend | Validación del candidato, Android QA e entrevistas consentidas |
| Producción | `https://api.upcx.tech` / `https://app.upcx.tech` | Neon y R2 de producción; Resend | Solo candidato probado y promovido |

Los hosts de staging son configuración propuesta, no URLs verificadas. `deploy/render.staging.yaml` crea recursos nuevos solo si se importa expresamente; el archivo de producción es una referencia para adoptar servicios existentes, no una segunda pila. Usar bases y claves limitadas por entorno; no copiar cuentas, conversaciones o comprobantes reales a staging. Conservar R2 privado y la API como único acceso a comprobantes.

La web estática genera `dist/config.json` mediante `scripts/write-runtime-config.mjs` con `UPCX_API_ORIGIN`. Render reescribe rutas SPA a `/index.html` y evita cachear la configuración. En producción la web usa `credentials: include` hacia la API del mismo sitio `upcx.tech`, sin depender de un proxy `/api` del hosting. CORS debe listar el origen exacto de la app y `https://upc-x.github.io` para el soporte de la landing. Las cookies no necesitan extenderse a la landing: el soporte de visitantes omite credenciales.

## Configuración previa del titular

1. Integrar y publicar los cambios en los tres repositorios; registrar los SHA completos de 40 caracteres. No se pueden verificar en GitHub cambios que solo existen en el equipo local.
2. Configurar `REPOS_READ_TOKEN` en `upcx-api`: lectura de contenidos limitada a `upcx-web` y `upcx-mobile`, con caducidad. No usar un token personal de acceso general. Si la organización dispone de GitHub App, sustituirlo por un token de instalación con `contents:read`.
3. Preparar staging con el Blueprint propuesto, DNS/TLS y sus secretos Neon/R2/Resend. Mantener `autoDeployTrigger: off`.
4. Usar **secrets y variables del repositorio**, compatibles con GitHub Free privado. Crear secrets `STAGING_RENDER_API_KEY` y `PRODUCTION_RENDER_API_KEY`; variables `STAGING_RENDER_API_SERVICE_ID`, `STAGING_RENDER_WEB_SERVICE_ID`, `STAGING_API_ORIGIN`, `STAGING_WEB_ORIGIN` y las cuatro equivalentes con prefijo `PRODUCTION_`. Los IDs apuntan al entorno correspondiente. Los nombres esperados son `upcx-api-staging`/`upcx-web-staging` y `upcx-api`/`upcx-web`; el controlador los verifica además del repositorio. Si los servicios existentes tienen otro nombre, reconciliar su configuración explícitamente antes de adoptar el procedimiento. Los dispatch de promoción/distribución se limitan a `main`. `deploy.yml` puede promover automáticamente a staging un candidato exitoso de `main` mediante `workflow_run`, únicamente si el titular configura la variable de repositorio `STAGING_AUTO_DEPLOY_ENABLED=true`; se deja sin activar durante esta implementación. Limitar quién tiene escritura y puede activar workflows; registrar la revisión humana del corte y su aceptación por separado. No se presupone protección de rama o revisores obligatorios disponibles en el plan.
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
4. El controlador llama a Render con `commitId` para API y web, espera `live`, compara cada SHA devuelto, consulta readiness una vez y comprueba que `/config.json` apunta a esa API. Solo entonces publica `staging-receipt/receipt.json`.
5. Validar el recorrido en navegador y teléfono; registrar el corte y la revisión/aceptación humana en la matriz de evidencia. El recibo staging acredita despliegue y checks técnicos, no una auditoría UX ni aprobación de un usuario. Antes de la promoción, completar respaldo/restauración y revisar los cambios Flyway. Los cambios de esquema deben permitir que el artefacto anterior siga funcionando mientras se recupera el servicio.
6. Ejecutar el mismo workflow con `environment=production`, el mismo candidate run ID y el staging run ID. El gate exige un recibo staging exitoso de `deploy.yml` (dispatch o workflow_run) con el mismo digest y los mismos tres SHA. La API y la web se despliegan por los SHA probados; producción no toma automáticamente lo último de `main`.

El despliegue es secuencial API → web; si la web falla, el proceso no marca la entrega como completada. Detener la promoción, registrar el estado parcial y recuperar según el procedimiento siguiente. El proceso no asegura atomicidad entre proveedores. La landing conserva GitHub Pages; registrar y revisar su SHA aparte antes de publicar cambios de contenido/soporte.

## Android QA y Firebase App Distribution

La variante `qa` usa package `pe.edu.upc.upcx_mobile.qa`, nombre `UPC-X QA` y API HTTPS de staging; `prod` conserva el package de producción. La clave de firma debe ser estable para que Android permita actualizar instalaciones previas. El titular custodia la clave y su respaldo. App Distribution acepta APK firmado; no requiere publicar en Google Play ni incorporar SDK de Firebase al cliente para esta función.

1. Crear proyecto Firebase Spark y registrar exactamente el package QA. Crear un grupo con testers que hayan consentido la invitación; no incluir correos en Git. La automatización no crea ni invita grupos por sí sola, pero distribuir a un grupo existente notifica a sus integrantes: no ejecutar hasta acordar esa distribución.
2. Crear una service account con rol **Firebase App Distribution Admin**. Configurar Workload Identity Federation desde GitHub: issuer de Actions y condición limitada al repositorio `UPC-X/upcx-api`, ref `refs/heads/main` y claim `workflow_ref` igual a `UPC-X/upcx-api/.github/workflows/distribute-android.yml@refs/heads/main`, permitiendo impersonar únicamente esa cuenta. Al no usar GitHub environments, el `sub` de referencia es `repo:UPC-X/upcx-api:ref:refs/heads/main`. Verificar los claims en la configuración del proveedor sin imprimir el JWT en logs. No configurar una confianza abierta a cualquier repositorio. No es necesario generar una clave JSON duradera.
3. Configurar variables del repositorio: `QA_GCP_WORKLOAD_IDENTITY_PROVIDER`, `QA_FIREBASE_SERVICE_ACCOUNT`, `QA_FIREBASE_APP_ID`, `QA_FIREBASE_TESTER_GROUP`, `QA_API_ORIGIN=https://api-staging.upcx.tech`. Secrets de repositorio: `REPOS_READ_TOKEN`, `QA_UPCX_KEYSTORE_BASE64`, `QA_UPCX_KEYSTORE_PASSWORD`, `QA_UPCX_KEY_ALIAS`, `QA_UPCX_KEY_PASSWORD`. El workflow materializa las cuatro variables `UPCX_KEYSTORE_*` esperadas por Gradle solamente durante el build. Base64 solo transporta el archivo; la protección la proporciona el almacén de secretos.
4. Ejecutar `distribute-android.yml` con candidate run ID y staging run ID exitosos. El gate comprueba el mismo corte. Se obtiene el SHA móvil sellado, se compila QA release firmado con build number creciente y se distribuye mediante Firebase CLI 15.34.1 autenticada por ADC/WIF. El archivo de clave temporal se elimina incluso si falla.
5. Guardar en evidencia el enlace de experiencia del tester (`testing_uri`), versión/build/SHA, package, dispositivo, aceptación, descarga e instalación. No usar como enlace documental el `binary_download_uri`, que caduca en una hora. Los builds duran 150 días y las invitaciones 30 días.

Firebase `upc-x-4aaaa` y su App ID ya fueron aportados por el titular y registrados como variables de Actions. Se generó una clave QA estable en carpeta local restringida y se configuraron los cuatro secretos de firma; el respaldo del titular sigue pendiente. El titular ejecutó el script WIF y aportó el provider y la cuenta de servicio, registrados en variables de Actions. La autenticación efectiva se comprobará en el workflow de main. El titular informó el grupo `upcx-qa-testers` y se registró su alias en `QA_FIREBASE_TESTER_GROUP`; su existencia efectiva, participantes consentidos y la ejecución con instalación real siguen pendientes de comprobar. El [procedimiento Cloud Shell](../deploy/activation-checklist.md#conectar-firebase-con-github-desde-cloud-shell) completa el acceso sin clave de cuenta de servicio. Un APK debug descargable de CI no prueba distribución ni uso remoto. `prod` puede compilarse con su origen HTTPS y clave del titular; no se publica una app de producción en esta primera distribución QA.

## Monitoreo, alertas y notificación

Render proporciona CPU/RAM, volumen de solicitudes y logs; algunas funciones, incluidos percentiles de latencia, requieren workspace Pro. Este corte gratuito mide latencia con pruebas controladas y distingue arranque en frío de operación activa. Los logs correlacionan `X-Request-Id`; no capturar cuerpos de mensajes, correos, tokens ni comprobantes.

| Señal | Componente / acción | Evidencia necesaria |
|---|---|---|
| Fallo de build/deploy o proceso unhealthy | Render Notifications → email del responsable | Evento, hora, recepción, diagnóstico y recuperación en staging |
| Fallo de pruebas / integración / promoción | Estado Actions y avisos de fallos del responsable que activa el workflow | Enlace al run y aviso recibido |
| RAM, CPU, volumen HTTP | Panel nativo Render durante sesión de uso | Captura sin secretos y periodo observado |
| Dependencias / configuración | Readiness y config.json después de desplegar; comprobación manual en sesión real | Recibo y resultado del recorrido |
| Problema comunicado por tester | Ticket/hallazgo con código y versión | Registro, prioridad, cambio y repetición del caso |

Configurar Render → Integrations → Notifications → Email y **Only failure notifications**; configurar avisos Actions y comprobar destinatario. El email de Render no cubre éxitos ni recuperaciones; esos eventos requieren Slack si se desea ese canal. No se ha conectado ni enviado ninguna notificación durante esta implementación.

Un proceso vivo puede perder conexión con Neon: liveness no sustituye readiness ni garantiza alertas de dependencia. No hay alertas automáticas por SLO de errores/latencia ni observación continua de negocio en este corte. Si se necesitan, incorporar telemetría push con reglas y un ensayo verificable antes de afirmarlo en el informe.

No configurar cron, UptimeRobot o pings a readiness/docs para mantener despierta la API. Render Free duerme tras 15 minutos sin tráfico y cualquier HTTP entrante puede despertarlo; el workspace comparte 750 horas mensuales. Neon también puede suspender cómputo inactivo. Los chats consultan con la app en primer plano: cerrar sesiones de prueba cuando terminan. Usar chequeos solo tras despliegue y durante sesiones reales; no programar precalentamiento artificial. Conservar mantenimiento al arrancar para recuperar lo pendiente durante suspensión.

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


## Cuota real de artefactos de Actions

La primera ejecución remota del PR #28 descargó Maven desde el CDN oficial y pasó Maven y las ocho pruebas Python, pero GitHub rechazó almacenar reportes por cuota de artefactos. La comprobación posterior pasó 214 pruebas Java, 14 Python, contrato y smokes; las subidas auxiliares siguieron bloqueadas. La API ejecuta contrato y smokes antes de esas cargas, con retención de siete días y aviso explícito; también se redujo a siete días `integration-reports`. El APK QA debug de CI es auxiliar y dura un día. Una carga fallida no equivale a un reporte publicado.

Los artefactos `candidate` y los recibos de staging/producción son **obligatorios**. Si falta espacio, la promoción permanece bloqueada: no se convierte una corrida sin procedencia descargable en un candidato aprobado. El diagnóstico de octubre encontró aproximadamente 372 GiB-h de almacenamiento acumulado de Actions, casi todo asociado al historial móvil, y un presupuesto de cero con bloqueo de uso adicional. El titular confirmó reinicio el 1/11/2026. El inventario visible actual solo contenía 46 reportes API (18,77 MiB); el tamaño actual y el consumo acumulado no son equivalentes.

La limpieza autorizada respalda los reportes antiguos con SHA256 y validación ZIP antes de retirarlos, preserva el más reciente de cada tipo y conserva las ejecuciones y logs. El registro local queda en `target/artifact-backup-20261026/manifest.json`, excluido de Git. Los resultados verificados se registran en el informe; no se borra un candidato ni un recibo ni se modifica el presupuesto. El cambio de retención afecta nuevas subidas, no reescribe la caducidad de artefactos existentes. Borrar disminuye espacio actual, pero no elimina consumo ya acumulado: esperar el recálculo de 6–12 horas no garantiza recuperar cuota del ciclo agotado. Ver [facturación de Actions](https://docs.github.com/en/billing/concepts/product-billing/github-actions).

Los logs y la evidencia local permanecen disponibles. La instalación y distribución de testers requieren el APK firmado y Firebase, además del staging validado. Render y Neon pueden gestionarse mediante sus conexiones o con la guía de preparación; sin acceso efectivo todavía no se considera staging creado.
