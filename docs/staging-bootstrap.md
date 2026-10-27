# Preparar staging sin mezclar datos de producción

Esta guía prepara el primer staging de UPC-X con cómputo gratuito y costes revisados por separado. No crea recursos al leerse ni aplica el Blueprint. La fuente final es `main`, con autodeploy desactivado.

**Estado comprobado el 27/10/2026:** los PR API #28, web #27 y móvil #15 se integraron en `develop`; los PR de entrega API #29, web #28 y móvil #16 se integraron en `main`, con autorización del titular y checks aprobados. El Blueprint y los scripts de entrega ya están en `main`. `autoDeployTrigger: off` evita despliegues por cambios posteriores, pero no garantiza omitir el primer build al crear un servicio. Aún no hay candidato sellado descargable ni servicios Render de staging.

| Dependencia | Estado verificado |
|---|---|
| Neon | Proyecto independiente `upcx-staging` (`late-frog-67072428`), Ohio, organización Free, cómputo fijo 0,25 CU. Base vacía y rol propietario propios; permiso de creación comprobado. El endpoint pasó a `idle` y registró suspensión por inactividad. |
| R2 | Bucket `upcx-media-staging`, Standard, ENAM, privado y vacío al terminar. Credencial `upcx-api-staging` limitada a los objetos de ese único bucket; caduca el 25/01/2027. El adaptador Java S3 de la API escribió, leyó y borró un PNG sintético; la misma clave recibió 403 al consultar una ruta inexistente del bucket productivo. `r2.dev` sigue deshabilitado y no hay dominios públicos. |
| Resend | Dominio `notifications.upcx.tech` verificado y envío habilitado. Clave `upcx-api-staging` creada con `sending_access`, restringida al dominio. Custodia local cifrada con Windows DPAPI en `.release-secrets/`, excluida de Git y del contexto Docker; transferencia a Render pendiente. |
| Render | Solo existen API/web productivas, ambas con autodeploy Off. Workspace Hobby sin tarjeta, gasto acumulado y proyectado de US$0. Usa 2/2 dominios incluidos; añadir los dos de staging cuesta US$0,50/mes. Staging todavía no creado. |
| DNS | Panel `manage.get.tech/dashboard/manage-domain` accesible mediante Chrome; sus CNAME productivos coinciden con DNS público. Namify conectado solo busca nombres/disponibilidad y no administra DNS. Los CNAME se configurarán cuando existan destinos Render reales y se resuelva el coste de dominios. |
| Actions | CI de `main` aprobó pruebas, pero rechazó las subidas por cuota. El titular confirmó mantener el presupuesto de cero y esperar al reinicio del 1/11/2026; no iniciar la promoción sin candidato descargable. |
| Android QA | Firebase Spark, aplicación QA y grupo `upcx-qa-testers` existentes; un verificador y ninguna versión distribuida. WIF efectivo, consentimiento y aceptación de la entrega aún pendientes. |

## Coste y límites

- **Neon:** organización Free y 0,25 CU; suspensión observada. No se habilitó facturación.
- **Render:** API Free y web estática, autodeploy Off. El panel mostró 153,73/750 horas, 122 MB/5 GB de tráfico y 5/500 minutos de pipeline, compartidos con producción. Los dos dominios incluidos ya están ocupados: `api-staging` y `app-staging` añadirían US$0,25/mes cada uno. No registrar esos dominios ni añadir tarjeta hasta acordar ese coste o validar una arquitectura gratuita alternativa; el Blueprint actual todavía los solicita. No añadir pings ni cómputo pagado. Sin tarjeta, exceder ciertas cuotas puede suspender servicios o impedir builds; no garantiza continuidad. El destino de notificaciones ya es Email con Only failure notifications; la recepción real todavía no se ha ensayado.
- **Resend:** límites de cuenta consultados: 100 correos/día y 3.000/mes, con 10 usados en el ciclo y cero ese día. Producción y staging comparten la cuota. La creación de la clave no envía correo ni cambia el plan.
- **R2:** Standard incluye cuota gratuita compartida de almacenamiento y operaciones; superar la cuota puede generar cobros. Ya existe una alerta de presupuesto activa de US$1. Es un aviso, no un corte de consumo ni un tope de facturación. La conexión OAuth permite consultar esa alerta, pero no las suscripciones de facturación: la verificación de importes actuales requiere el panel Billing del titular. No se activó ningún producto, plan ni servicio adicional de pago.
- **Actions:** conservar presupuesto de cero por decisión del titular y candidato/recibos obligatorios. Esperar al reinicio del 1/11 y comprobar después una carga real; esa fecha por sí sola no acredita desbloqueo. Borrar reportes no elimina el consumo ya acumulado del ciclo.

Referencias: [dominios Render](https://render.com/docs/custom-domains), [cuotas y suspensión Render Free](https://render.com/docs/free), [R2 precios](https://developers.cloudflare.com/r2/pricing/), [avisos de presupuesto](https://developers.cloudflare.com/billing/manage/budget-alerts/), [límites Resend](https://resend.com/docs/knowledge-base/account-quotas-and-limits).

## 1. Preparar Neon vacío y una identidad nueva

1. En la cuenta Neon del titular, crear un proyecto gratuito `upcx-staging` en la región compatible con la API de Ohio. Usar un proyecto vacío: no clonar una rama productiva con sus cuentas, mensajes o constancias.
2. Crear un rol nuevo para staging y una base `upcx_staging` de su propiedad. Ese rol debe poder crear las tablas y objetos de Flyway en su base; no reutilizar el usuario/contraseña de producción. Conservar aislamiento de proyecto y datos aunque el proveedor permita privilegios amplios dentro del proyecto nuevo.
3. En **Connect**, seleccionar esa base y ese rol; elegir conexión **directa**, sin hostname `-pooler`, para las migraciones Flyway. Confirmar que el host pertenece al proyecto staging y que la base aún no contiene tablas de UPC-X. Flyway creará el esquema desde las migraciones del candidato.
4. Preparar estas tres variables para introducirlas directamente en Render cuando se cree la API: `DB_URL`, `DB_USER`, `DB_PASSWORD`. No poner usuario o contraseña dentro de la URL, en Git, capturas o chat.

Formato JDBC de referencia, con host de staging real obtenido de Neon:

```text
jdbc:postgresql://HOST_DIRECTO_STAGING:5432/upcx_staging?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&channelBinding=require
```

`verify-full` valida certificado y hostname mediante el almacén de confianza de Java. No sustituirlo por un modo que acepte cualquier certificado. Mantener suspensión de cómputo y cuotas gratuitas; no habilitar facturación para completar esta guía. Ver [conexiones Neon](https://neon.com/docs/connect/connect-from-any-app) y [TLS de pgJDBC](https://jdbc.postgresql.org/documentation/use/).

## 2. Preparar R2 privado

1. En la cuenta Cloudflare que ya utiliza el producto, crear el bucket **Standard** `upcx-media-staging`. Mantener deshabilitados el acceso público, `r2.dev` y dominios públicos del bucket: las imágenes privadas se sirven por la API.
2. Crear una credencial S3 de R2 con permiso **Object Read & Write**, restringida exclusivamente a ese bucket. No reutilizar una clave limitada al bucket productivo ni dar acceso a todos los buckets para evitar configurar el nuevo permiso.
3. Copiar en el formulario seguro de Render `R2_ENDPOINT`, `R2_ACCESS_KEY_ID` y `R2_SECRET_ACCESS_KEY`. El endpoint es el endpoint S3 HTTPS de la cuenta, no una URL pública de imágenes. El Blueprint ya fija `R2_BUCKET=upcx-media-staging`.
4. Mantener el bucket inicialmente vacío y confirmar las cuotas de la cuenta existente. Si el proveedor solicita activar un producto con facturación, detener esa activación y revisarla con el titular antes de continuar.

No se necesita CORS público del bucket para la app: el backend es quien accede a R2. Ver [inicio de R2](https://developers.cloudflare.com/r2/get-started/) y [credenciales S3 y permisos](https://developers.cloudflare.com/r2/api/s3/tokens/).

## 3. Preparar Resend con dominio ya verificado

1. Comprobar en Resend que `notifications.upcx.tech` continúa verificado y permite el remitente `no-reply@notifications.upcx.tech`, definido como `MAIL_FROM` en el Blueprint.
2. Crear una clave independiente de **Sending access** limitada a ese dominio y guardarla como `RESEND_API_KEY` directamente en Render. No dar acceso completo a la cuenta ni publicar la clave en variables de la web.
3. Usar solamente destinatarios de prueba acordados y respetar las cuotas gratuitas compartidas. El alta de infraestructura no envía invitaciones ni correos por sí misma; la prueba posterior de OTP sí envía un mensaje al destinatario elegido.

Al reutilizar un dominio de envío ya verificado no hace falta inventar otro subdominio de correo. Si el dominio perdió su verificación, corregir los registros exactos que muestre Resend antes de probar OTP. Ver [permisos de claves Resend](https://resend.com/changelog/new-api-key-permissions).

## 4. Revisar y sellar el código antes de importar

1. Mantener Off en la API/web productivas del panel Render. En esta feature, `render.yaml` también queda con `autoDeployTrigger: 'off'` para reconciliar Git con el panel; no importar staging como si fuera el Blueprint productivo.
2. Revisar los PR de API, web y móvil. Antes de acordar la integración a `main`, verificar dependencias preparadas, ausencia de secretos y los checks. Esta guía no autoriza ni realiza ese merge automáticamente.
3. Tras la integración controlada, verificar en `main` el Blueprint, los workflows, `scripts/write-runtime-config.mjs` y `scripts/check-preview-build.mjs` de la web. Registrar los tres SHA finales de 40 caracteres.
4. Resolver primero el espacio de artefactos y ejecutar **Verified release candidate** desde `main` con esos SHA. Debe terminar exitosamente y guardar `candidate/candidate.json`; una corrida sin candidato descargable no basta. Los reportes de integración son opcionales y duran siete días; candidato y recibos obligatorios conservan treinta días.
5. Mantener `STAGING_AUTO_DEPLOY_ENABLED` sin activar mientras los servicios y DNS no estén preparados. No promover producción ni relajar los gates para saltar la cuota.

## 5. Crear solamente los dos recursos de staging

Con dependencias completas, candidato revisado y decisión sobre el coste de los dominios, abrir un **Blueprint nuevo de staging** desde el repositorio API, rama `main`, y seleccionar el archivo `deploy/render.staging.yaml`. No importar el Blueprint actual mientras se mantenga el requisito de coste cero sin una alternativa validada: solicita dos dominios adicionales que ya exceden la cuota incluida. Si el flujo no permite elegir ese archivo, configurar los dos servicios manualmente con esos mismos campos; no sustituir el Blueprint productivo ni cambiar el archivo raíz para crear staging.

Comprobar la vista previa antes de confirmar:

| Recurso | Fuente y configuración |
|---|---|
| `upcx-api-staging` | `UPC-X/upcx-api`, `main`, Docker, **Free**, Ohio, `/actuator/health/liveness`, autodeploy Off |
| `upcx-web-staging` | `UPC-X/upcx-web`, `main`, sitio estático sin plan de cómputo, `dist/`, autodeploy Off |

El Blueprint usa `sync: false` para solicitar secretos **durante la creación inicial**. Introducirlos directamente en Render:

| Campos | Origen privado |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Base y rol nuevos de Neon staging |
| `R2_ENDPOINT`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` | Credencial S3 limitada al bucket staging |
| `RESEND_API_KEY` | Clave de envío del dominio verificado |

Los valores no deben enviarse por chat ni guardarse en el informe. `sync: false` no vuelve a solicitar valores al actualizar un Blueprint existente: cualquier secreto nuevo se añade manualmente al servicio correspondiente. Ver [variables secretas de Blueprints](https://render.com/docs/blueprint-spec#prompting-for-secret-values).

La configuración pública ya incluye cookies seguras mediante el perfil `production`, medios R2, correo Resend, `WEB_ORIGIN=https://app-staging.upcx.tech,https://upc-x.github.io` y el origen web `UPCX_API_ORIGIN=https://api-staging.upcx.tech`. El nombre del perfil indica protecciones de ejecución; la separación staging la determinan sus recursos, datos y credenciales.

La creación puede iniciar builds inmediatamente. Evitar nuevos merges durante este arranque y comprobar qué commits usó Render; el build inicial por sí solo no acredita una promoción del candidato. Si un build falla, conservar el diagnóstico y corregir staging, sin cambiar a un plan pagado ni tocar producción. La primera entrega verificada se realiza después por los SHA exactos del candidato.

## 6. Configurar DNS y registrar los identificadores

Después de crear cada servicio, Render mostrará su hostname y el destino requerido para su dominio. No inventar esos destinos a partir del nombre del servicio ni apuntar los subdominios de staging a producción.

| Registro CNAME en la zona `upcx.tech` | Destino |
|---|---|
| `api-staging` | Valor exacto mostrado por el servicio API staging creado |
| `app-staging` | Valor exacto mostrado por el sitio web staging creado |

Registrar ambos dominios en sus respectivos servicios y esperar verificación DNS/TLS de Render. CNAME contiene solo hostname, sin `https://`, puerto o ruta. Mantener los hosts productivos y los registros de correo actuales. Web y API necesitan los subdominios del mismo sitio `upcx.tech` para la sesión cookie; no dar por equivalente una prueba entre dos hosts gratuitos distintos.

Con los IDs reales ya disponibles, registrar en GitHub las variables no secretas:

```text
STAGING_RENDER_API_SERVICE_ID = ID real de upcx-api-staging
STAGING_RENDER_WEB_SERVICE_ID = ID real de upcx-web-staging
STAGING_API_ORIGIN = https://api-staging.upcx.tech
STAGING_WEB_ORIGIN = https://app-staging.upcx.tech
```

`STAGING_RENDER_API_KEY` ya está guardado como secret de Actions. Ningún ID de ejemplo sustituye un servicio real; comprobar nombre, repositorio, tipo y autodeploy Off antes de registrarlo.

## 7. Primera promoción y aceptación

Ejecutar **Promote verified candidate** desde `main`, con `environment=staging` y el run ID de integración exitoso. El controlador verifica procedencia, despliega API/web por SHA exacto, comprueba `live`, readiness y `/config.json`, y guarda un recibo staging únicamente si pasa todo. No copiar el run ID de una corrida fallida ni de otra rama.

Tras DNS/TLS y la entrega técnica, comprobar un recorrido real con datos de prueba: OTP acordado, sesión web, publicación/imagen, conversación, acuerdo y constancia privada. Registrar versión, resultado y evidencia. Solo después considerar activar staging automático, distribuir Android QA a testers consentidos y comenzar entrevistas. El recibo técnico no sustituye revisión humana ni auditoría UX. Producción conserva su promoción explícita posterior al respaldo/restauración y aceptación del mismo candidato.

No configurar pings para mantener despierto Render Free. Dejar que staging duerma fuera de las sesiones reales y revisar las cuotas compartidas de Render, Neon, R2, Resend y Actions. La preparación o el arranque en frío no acreditan disponibilidad continua.

La estructura del Blueprint se valida con el [JSON Schema oficial de Render](https://render.com/schema/render.yaml.json). Esa validación comprueba campos; no demuestra permisos, recursos creados, DNS/TLS ni conectividad con proveedores.
