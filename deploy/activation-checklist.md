# Activación externa pendiente

Estado al 26/10/2026: código y automatización preparados; todavía no se ha ejecutado una promoción, distribución o envío. El titular creó Firebase y entregó sus identificadores; las variables y los secretos de firma QA ya están registrados en GitHub. El titular ejecutó el alta de identidad Google con --apply y se registraron sus dos variables; falta comprobar esa autenticación desde el workflow en main, verificar Render y realizar la primera distribución. No se supone acceso administrativo ni se reutilizan credenciales existentes sin configuración explícita.

## Datos no secretos que puede registrar el titular

| Dato | Valor / estado |
|---|---|
| Firebase Project ID | `upc-x-4aaaa`; registrado en `QA_GCP_PROJECT_ID` |
| Firebase Android App ID (`1:…:android:…`) | Registrado por el titular: `1:261953097015:android:8585f3c5d3ad769c4c9eb2`, variable `QA_FIREBASE_APP_ID` |
| Identidad Google QA | El titular ejecutó el script --apply; provider y service account registrados en variables de Actions. Autenticación efectiva pendiente del workflow |
| Grupo de testers consentidos / alias | Titular informó `upcx-qa-testers`; variable `QA_FIREBASE_TESTER_GROUP` registrada. Existencia y consentimiento pendientes de comprobar; no copiar correos a Git |
| Render API producción: nombre e ID | `upcx-api`, `srv-db2ijcd9fdbs739hs4vg`, dominio `api.upcx.tech`; informado por el titular y registrado en variables de producción |
| Render web producción: nombre e ID | `upcx-web`, `srv-db43rhjtqb8s73dvbhvg`, dominio `app.upcx.tech`; informado por el titular y registrado en variables de producción |
| Render API/web staging: nombres e IDs | Pendiente; `upcx-api-staging`, `upcx-web-staging` propuestos |
| Orígenes DNS/TLS de staging | Pendiente de crear/verificar |
| Responsable y destino de alertas | Pendiente de confirmar; registrar correo en canal privado |
| Firma QA estable | Generada localmente con acceso restringido y configurada en cuatro secretos `QA_UPCX_*`; copia del titular pendiente |
| Revisión humana del candidato / aceptación del piloto | Pendiente; distinta del recibo técnico de staging |

Project ID/App ID/service IDs no son contraseñas. Claves API, service account JSON, keystore, passwords y tokens deben configurarse directamente como secrets fuera de esta tabla y fuera del chat público.

## Orden de activación

1. Crear proyecto Firebase **Spark**, registrar app Android QA y abrir App Distribution. Para distribuir APK no hace falta activar Blaze, Google Play, Firestore, Test Lab ni incluir SDK Firebase en Flutter.
2. Preparar grupo de testers con consentimiento y confirmar quién autoriza la distribución, que enviará notificaciones del proveedor.
3. Configurar firma QA estable y ADC/WIF restringido al repositorio, `main` y workflow de distribución, siguiendo el [runbook](../docs/release-runbook.md).
4. Verificar servicios Render existentes, cuotas gratuitas, secretos de repositorio con prefijos, datos separados de staging y dominios. No importar el ejemplo de producción como una pila duplicada.
5. Publicar los cambios y ejecutar integración con los tres SHA completos. La interfaz local modificada todavía no constituye un candidato remoto.
6. Promover staging por dispatch o habilitar `STAGING_AUTO_DEPLOY_ENABLED=true` después de configurar recursos. Registrar recibo técnico y ejecutar las tareas de validación humana.
7. Distribuir QA a su grupo, verificar instalación en un Android real y completar entrevistas/auditorías. Registrar Firebase testing URI y Stream con acceso acordado.
8. Ensayar respaldo/restauración y alerta en staging. Solo después decidir la promoción de producción por dispatch del mismo candidato.

Hasta completar esas acciones, las casillas cloud y empíricas del informe permanecen pendientes. La automatización falla si faltan secretos, cambia el SHA, un check falla, el servicio corresponde a otro repositorio/nombre o se intenta producción sin recibo staging del mismo corte.


## Conectar Firebase con GitHub desde Cloud Shell

El proyecto ya existe. El script [firebase_wif_setup.py](../scripts/firebase_wif_setup.py) prepara exclusivamente la identidad de distribución QA: restringe acceso al ID del repositorio y organización, `main` y el workflow de distribución. No crea una clave JSON de cuenta de servicio, no configura facturación y no invita testers.

1. Abrir [Cloud Shell del proyecto](https://console.cloud.google.com/cloudshell/editor?project=upc-x-4aaaa).
2. Subir `scripts/firebase_wif_setup.py` con el menú de carga de Cloud Shell.
3. Revisar lo que configura: `python3 firebase_wif_setup.py`.
4. Aplicar como titular: `python3 firebase_wif_setup.py --apply`.
5. Al finalizar, registrar las dos variables no secretas impresas: `QA_GCP_WORKLOAD_IDENTITY_PROVIDER` y `QA_FIREBASE_SERVICE_ACCOUNT`. La comprobación previa exige el número de proyecto `261953097015` correspondiente al App ID provisto.

Los secretos `STAGING_RENDER_API_KEY` y `REPOS_READ_TOKEN` ya figuran en GitHub; la consulta de metadatos no permite leer sus valores ni demuestra que tengan permisos efectivos. Las variables Firebase/WIF y el alias `upcx-qa-testers` también están registrados. Los identificadores de aplicación, provider, cuenta de servicio y grupo no son contraseñas. El preflight de lectura comprueba acceso a archivos de web/móvil y a los dos servicios Render existentes; no crea recursos ni ejecuta despliegues.

Antes de distribuir falta disponer del staging validado, verificar la autenticación Google y confirmar el grupo y consentimiento de participantes. El APK QA apunta a `https://api-staging.upcx.tech`; subir un archivo no hace que ese entorno exista.

La clave QA y su configuración permanecen en `.release-secrets/`, carpeta excluida de Git y con ACL del usuario de Windows. El titular debe guardar una copia privada de esa carpeta. No colocarla en el informe, artefactos de Actions ni enlaces de descarga públicos.

GitHub informó cuota de artefactos agotada y el titular confirmó el reinicio del ciclo el 1/11/2026. El diagnóstico moderno de billing mostró consumo acumulado de octubre, distinto del tamaño de artefactos visibles. La limpieza autorizada de reportes antiguos requiere respaldo y conservación del último por tipo; su registro local está en `target/artifact-backup-20261026/manifest.json`. No se eliminan ejecuciones, candidatos ni recibos ni se modifica el presupuesto de cero. Los checks siguen ejecutándose; la promoción requiere que candidato y recibos puedan guardarse y descargarse. Borrar reportes o reducir su retención no elimina consumo ya acumulado del ciclo.

El intento 2 del preflight confirmó que API y web productivas tienen autodeploy Off y siguen activas. Esta feature reconcilia el archivo raíz; preparar las dependencias e importar staging en el orden de [staging-bootstrap.md](../docs/staging-bootstrap.md).
