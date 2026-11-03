# Evaluación del corte F y del SQL medido

Evaluación local del 3 de noviembre de 2026. **Se mantiene la JVM con AppCDS; no se ha implementado ni promovido un ejecutable nativo.** La generación AOT funciona en la prueba local, pero el código actual no satisface el requisito de usar el mismo ejecutable con proveedores elegidos al arrancar. No se modificaron proveedores, SDK, consultas ni recursos remotos para esta evaluación.

## Prueba AOT realizada

Se utilizó la imagen local `upcx-perf:cds`, ID `sha256:eb0bdacce8e899d7f7a1e5644d8620632e8cf4edbc260a5e49c81d7715c82aec`, Spring Boot 4.1.1 y Temurin 21.0.13. Dentro de un contenedor descartable se ejecutó:

```sh
java -cp 'app.jar:lib/*' org.springframework.boot.SpringApplicationAotProcessor \
  pe.edu.upc.upcx.UpcxApiApplication \
  /tmp/aot/sources /tmp/aot/resources /tmp/aot/classes pe.edu.upc upcx-api
```

El procesador terminó correctamente en aproximadamente cinco segundos, sin una base de datos ni credenciales. Una ejecución adicional sin desactivar Flyway también terminó y generó `FlywayAutoConfiguration__BeanDefinitions.java`. Esta fase prepara definiciones de beans, no arranca toda la aplicación ni compila un binario nativo.

Se repitió con `--upcx.mail-provider=log --upcx.media-storage=r2 --upcx.web-dir=/tmp/synthetic-web --upcx.web-origin=https://synthetic-staging.invalid`. Los archivos generados permiten comprobar el cambio del grafo:

| Configuración de generación | Beans de la aplicación observados | Beans ausentes |
|---|---|---|
| Predeterminada | `SmtpOtpMailer`, `LocalMediaStorage` | `LogOtpMailer`, `HttpMailConfiguration`, `R2MediaStorage`, `HostedWebConfiguration` |
| Log, R2 y web alojada | `LogOtpMailer`, `R2MediaStorage`, `HostedWebConfiguration` | `SmtpOtpMailer`, `HttpMailConfiguration`, `LocalMediaStorage` |

La combinación predeterminada no podría convertirse después en Resend/R2 cambiando únicamente variables de entorno de un binario AOT. Spring documenta que las condiciones que deciden qué beans existen quedan resueltas durante AOT. [Documentación de Spring sobre AOT](https://docs.spring.io/spring-boot/reference/packaging/native-image/introducing-graalvm-native-images.html).

## Bloqueantes y cuestiones pendientes

1. **Selección de proveedores.** Los seis puntos concretos son `HttpMailConfiguration`, `LogOtpMailer`, `SmtpOtpMailer`, `R2MediaStorage`, `LocalMediaStorage` y `HostedWebConfiguration`, todos con `@ConditionalOnProperty`. Para un único ejecutable deben conservarse definiciones estables y delegar en una selección al arrancar. Los adaptadores inactivos no deben exigir claves, crear directorios ni conectarse. La validación que restringe el correo de log a staging debe seguir aplicándose. Cambiar solo los condicionales de la aplicación tampoco demuestra que todas las autoconfiguraciones de correo/Flyway necesarias estén incluidas: hay que probar la matriz completa.
2. **Reflexión de filas JDBC.** La búsqueda de recursos AOT generados no encontró entradas para `Student`, `PendingSignup`, `Conversation` ni `Message`, que llegan a `JdbcClient.query(Class)`. Deben revisarse sus constructores y registrarse hints cuando proceda, o utilizar mappers explícitos. Es una falta de evidencia de compatibilidad; todavía no es un error observado al ejecutar un nativo.
3. **Herramientas.** No existe `native-image` en el PATH local ni en la imagen Temurin utilizada; los JDK locales inspeccionados son Temurin 21 y Oracle 26. No hay una imagen GraalVM local. Por tanto no se midieron compilación nativa, memoria del compilador ni arranque del ejecutable. Un binario generado en Windows tampoco demostraría la entrega Linux de Render: el destino incluye sistema operativo y arquitectura. [Referencia de Native Image](https://www.graalvm.org/latest/reference-manual/native-image/).
4. **Construcción y promoción.** El parent Maven de Spring Boot ya aporta un perfil `native` en `pluginManagement`; afirmar que no existe ningún soporte Maven sería incorrecto. Este proyecto todavía no declara la ejecución de `native-maven-plugin`, los argumentos de compatibilidad, la entrega del asset por SHA ni su descarga validada por los Dockerfile. Los Dockerfile actuales empaquetan un JAR extraído y AppCDS. También falta probar que el candidato, staging y producción usan exactamente el mismo ejecutable.
5. **Dependencias.** Ya no hay imports de AWT/ImageIO en `src/main`. El SDK AWS sigue presente, pero sus JAR locales `s3` y `sdk-core` incluyen recursos `META-INF/native-image`. No hay evidencia para afirmar que el SDK por sí solo impide compilar. Su sustitución por SigV4 propio se decidiría por compilación/memoria medidas y pruebas de firma, no por una incompatibilidad supuesta.

No se ha cumplido la puerta de salida: compilación Linux en menos de 20 minutos en el runner previsto, arranque menor de 15 segundos con 0,1 CPU/512 MB, y smokes API/móvil/web contra ese binario. Son **criterios sin verificar**, no resultados fallidos de una compilación realizada.

La siguiente prueba debe conservar Flyway durante la generación AOT. Desactivarlo en esa fase elimina sus beans del grafo; que la prueba local AOT funcione sin una base demuestra que no hace falta eliminarlo para generar las definiciones. La opción `spring.flyway.enabled=false` del entrenamiento AppCDS actual tiene otro alcance: comparte clases y la JVM vuelve a resolver los beans al arrancar normalmente.

## Por qué continúa AppCDS

La ruta actual extrae el JAR, entrena `app.jsa` sin claves ni base de datos y usa `-XX:+UseSerialGC` tanto al entrenar como al ejecutar. Conserva la selección de proveedores al arrancar y el proceso actual de entrega por SHA. Las mediciones JVM locales bajo cuota se conservan en docs/rendimiento.md y sus JSON de evidencia. No prueban las metas nativas ni el tiempo de despertar remoto de Render.

## SQL: decisión a partir del banco disponible

Fuente: `docs/perf-jar-sin-archivo.json`, 5001 avisos y 20 000 mensajes sintéticos. El banco coloca todos los mensajes en una única conversación, utiliza una inserción masiva de avisos con tiempos iguales y muestra planes con bloques ya en memoria. Cada EXPLAIN es una observación, no una distribución de latencias.

| Consulta del banco | Ejecución | Planificación | Bloques compartidos leídos de caché | Observación |
|---|---:|---:|---:|---|
| Catálogo simple, 100 IDs | 1.097 ms | 0.617 ms | 137 | Limit |
| Bandeja con OR | 0.102 ms | 0.962 ms | 4 | Nested Loop |
| Bandeja con UNION | 0.129 ms | 0.777 ms | 7 | Unique |
| Últimos 200 mensajes | 0.064 ms | 0.455 ms | 7 | Limit |

**No se cambian consultas con estos datos.** La diferencia es demasiado pequeña y una sola conversación no representa una bandeja grande. El plan de NotificationRepository.summary no está incluido, de modo que no hay una medición que justifique reescribirlo.

El catálogo simple sí revela un candidato medible: comparar el índice propuesto `(status, created_at DESC, id DESC)` y un índice parcial `(created_at DESC, id DESC) WHERE status IN ('available','reserved')` contra el actual. Antes de añadirlos hay que medir la consulta completa de `ListingQueryRepository`, sus filtros, `COUNT`, favoritos y fotos, con fechas distribuidas y estados mezclados; luego comparar mediana/p95, buffers y coste de escrituras. La consulta medida aquí solo devuelve IDs y no representa todo el endpoint, cuya mediana fue 1002.971 ms en esta ejecución.

Se conserva `COUNT`: tanto el catálogo móvil como los servicios web consumen `X-Total-Count`. Los mensajes ya usan un índice adecuado en la muestra; no hay evidencia de necesidad de otro. Una nueva prueba debería repartir conversaciones entre muchos compradores y vendedores, incluir cuentas sin conversaciones y medir por separado bandeja y resumen de no leídos. La existencia de una mejora posible no justifica alterar ahora la semántica de paginación.
