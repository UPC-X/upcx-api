# Staging gratuito con una sola URL

Staging usa un único servicio `upcx-staging` de Render Free. Spring Boot sirve la web compilada en `/` y la API en `/api`. No se registran dominios personalizados ni se crea un sitio estático adicional. Producción mantiene sus servicios y dominios separados.

## Estado y coste

El titular eligió no activar cobros en esta etapa y mantener Actions en US$0, esperando al reinicio de su cuota del 1/11/2026. Una carga real debe confirmar que la cuota volvió a estar disponible; el candidato descargable sigue siendo obligatorio.

- **Render:** workspace Hobby confirmado `tea-db2i41gae00c73aekn2g`, sin tarjeta, límite de gasto de pipeline US$0 y avisos Email / Only failure notifications. No añadir pings, discos ni cómputo pagado. Las horas, tráfico y builds gratuitos se comparten con producción; superar cuotas puede suspender servicios o builds. La web también espera al arranque en frío de la API.
- **Neon:** proyecto independiente `late-frog-67072428`, Ohio, Free, base `upcx_staging`, rol propietario propio y cómputo fijo de 0,25 CU. Se comprobaron suspensión por inactividad, JDBC directo con TLS verificado, permiso CREATE y ausencia de tablas de aplicación. No se ha aplicado Flyway cloud.
- **R2:** `upcx-media-staging`, Standard, privado, sin r2.dev ni dominios públicos. La credencial S3 solo accede a ese bucket y caduca el 25/01/2027. El adaptador Java escribió, leyó y borró un PNG sintético; recibió 403 ante una ruta inexistente del bucket productivo. El bucket quedó vacío.
- **Resend:** `notifications.upcx.tech` verificado, clave staging de solo envío limitada al dominio y remitente `no-reply@notifications.upcx.tech`. Cupo gratuito consultado: 100/día y 3.000/mes, por cuenta. Staging no lo gasta: su imagen define `STAGING_MAIL_PROVIDER=log` y deja cada mensaje en su log. No se enviaron correos de prueba externos.
- **Cloudflare:** R2 Paid ya estaba habilitado en la cuenta; el panel mostró US$0 observado y proyectado para el ciclo 23/10–22/11. La alerta existente de US$1 avisa y no corta consumo. No activar facturación ni productos adicionales; conservar uso dentro de las cuotas incluidas. Este cambio elimina el coste de dominios de staging en Render, no modifica la facturación existente de otros proveedores.

Credenciales locales cifradas con Windows DPAPI en `.release-secrets/`, excluidas de Git y Docker. Existe copia cifrada privada fuera del repositorio. No publicar claves, contraseñas, capturas de secretos ni valores en informes.

## 1. Verificar y sellar los tres repositorios

1. Integrar los PR revisados y con checks aprobados en `main`. Registrar SHA completos de API, web y móvil. Autodeploy productivo y staging permanecen Off.
2. Ejecutar **Verified release candidate** desde `main` con los tres SHA. Verifica API/contrato, web y móvil; construye `deploy/Dockerfile.staging` desde el SHA API y obtiene el SHA web exacto mediante un secreto BuildKit.
3. El contenedor sirve ambos componentes. Playwright prueba esa web compilada y la API desde un mismo origen, sin servidor Vite. Los smokes Python/Dart usan la misma API y Mailpit sintético.
4. Exigir corrida exitosa y `candidate/candidate.json` descargable. No saltar el gate por falta de cuota. Mantener `STAGING_AUTO_DEPLOY_ENABLED` sin activar.

`/release.json` identifica ambos SHA empaquetados y `/config.json` devuelve `{"apiBase":""}`. Se sirven sin caché; los assets con hash usan caché inmutable. Las rutas SPA no sustituyen errores de `/api`, health ni archivos ausentes.

## 2. Preparar acceso privado al build antes de importar

El repositorio web es privado y el secreto `REPOS_READ_TOKEN` ya existe en Actions. No copiarlo al chat ni pasarlo como Docker ARG.

1. Registrar en Actions `STAGING_RENDER_WORKSPACE_ID=tea-db2i41gae00c73aekn2g`, después de confirmar el workspace.
2. Ejecutar **Promote verified candidate** desde `main`, entorno `staging`, run ID del candidato y `prepare_build_access=true`.
3. Tras comprobar el mismo gate de candidato, el workflow prepara únicamente el grupo `upcx-staging-build`, con el archivo secreto `upcx-web-read-token`. No crea servicios, despliega ni produce un recibo de aceptación.
4. El Blueprint referencia ese grupo. Render monta el archivo solo en la instrucción de build que obtiene el código. Está excluido del contexto copiado y de Git. El runtime usa un usuario sin privilegios.
5. Al renovar el token de lectura en Actions, repetir esta preparación antes de un nuevo build. Nunca vincular el grupo a producción.

## 3. Crear un solo servicio de staging

Con candidato descargable y acceso de build preparado, importar un Blueprint nuevo desde `UPC-X/upcx-api`, rama `main`, archivo `deploy/render.staging.yaml`.

Revisar: un único `upcx-staging`, Dockerfile `deploy/Dockerfile.staging`, **Free**, Ohio, liveness `/actuator/health/liveness`, autodeploy Off, sin dominios ni discos. No importar el Blueprint productivo ni crear `upcx-web-staging`.

Introducir en Render, sin publicar valores:

| Variable | Fuente |
|---|---|
| `UPCX_WEB_SHA` | SHA web completo del candidato |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Neon staging, conexión directa |
| `R2_ENDPOINT`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | Credencial S3 del bucket staging |
| `RESEND_API_KEY` | Clave de envío staging; solo se usa si `STAGING_MAIL_PROVIDER=resend`, para comprobar la entrega real |

Formato de DB_URL, sin usuario ni contraseña dentro de la URL:

```text
jdbc:postgresql://HOST_DIRECTO_STAGING:5432/upcx_staging?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&channelBinding=require
```

La creación puede iniciar un build. Mantener `main` en el SHA API acordado durante el arranque; el build inicial no sustituye la promoción. El perfil `production` activa protecciones y cookies Secure; los recursos y credenciales propios determinan el aislamiento de staging. El origen CORS se obtiene de la URL asignada al propio servicio.

No hacen falta CNAME staging ni cambios en Namify/Cloudflare DNS. Los registros productivos permanecen en el panel DNS actual.

## 4. Registrar el destino real y promover

Render asignará el hostname HTTPS gratuito. No deducirlo del nombre del servicio.

- `STAGING_RENDER_SERVICE_ID`: ID real de `upcx-staging`.
- `QA_API_ORIGIN`: origen HTTPS real asignado por Render, sin ruta. Se usa en Android firmado y debe coincidir con el recibo.
- `QA_MEDIA_URL`: origen HTTPS del CDN de staging, `https://media-staging.upcx.tech`. Sin él el flujo de distribución se detiene, porque cada foto esperaría a que la API despierte.
- `STAGING_RENDER_API_KEY`: secreto ya existente en Actions.

No usar las antiguas variables de staging para dos servicios ni los hosts `api-staging.upcx.tech` / `app-staging.upcx.tech`. Eliminar esas variables si se hubieran creado; no retirar variables productivas. Hasta conocer el hostname, no configurar una URL ficticia para distribución.

Ejecutar **Promote verified candidate** con el mismo run ID, `environment=staging` y `prepare_build_access=false`. El controlador exige servicio Free, repositorio/nombre correctos, autodeploy Off y ausencia de dominios personalizados. Fija el SHA web, despliega el SHA API exacto y comprueba live, readiness, configuración same-origin y ambos SHA empaquetados. Solo entonces guarda `staging-receipt/receipt.json` (schema 2, layout single-service).

## 5. Aceptación y entrega

Validar registro con el código del log (Render → `upcx-staging` → Logs, `Correo de staging, no enviado`), sesión y logout, rutas directas, publicación/imagen, conversación, acuerdo y comprobante privado. Completar respaldo/restauración y ensayo de alerta/recuperación con datos de prueba. Android se distribuye solo al grupo acordado y consentido, con el origen del recibo verificado.

Producción sigue desplegando API y web separadas por sus SHA del mismo candidato. La aceptación de staging no prueba por sí sola DNS/CORS/cookies entre los hosts productivos; verificar esa configuración durante su entrega. UI/UX queda para la fase final indicada por el titular.

Referencias: [Render Free](https://render.com/docs/free), [secretos Docker](https://render.com/docs/docker-secrets), [Blueprints](https://render.com/docs/blueprint-spec), [R2 precios](https://developers.cloudflare.com/r2/pricing/). El procedimiento general, distribución y recuperación están en [release-runbook.md](release-runbook.md).

## Corte de eficiencia pendiente de adoptar

El código 0.10.0 no acredita cambios cloud ni una nueva QA. Preservar la instalación QA (9) hasta terminar su revisión y recibir el OK de Luis. Antes de activar medios públicos seguir la migración y el orden de configuración de [release-runbook.md](release-runbook.md): bucket staging privado para comprobantes, bucket staging público distinto para fotos, credenciales limitadas y purga de caché al eliminar una cuenta. Los clientes no activan URL directa hasta migrar las fotos antiguas. El runtime mantiene la misma JVM extraída/CDS para producción y staging; el entrenamiento del build no solicita base, R2 ni correo. Los gates del experimento nativo siguen pendientes según [native-evaluation.md](native-evaluation.md).
