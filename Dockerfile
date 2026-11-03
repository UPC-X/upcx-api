FROM eclipse-temurin:21-jdk AS build
# The wrapper pins the ZIP checksum; without unzip it switches archives and fails validation.
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline
COPY src src
COPY docs docs
RUN ./mvnw -B package -DskipTests
RUN cp target/*.jar app.jar && java -Djarmode=tools -jar app.jar extract --destination runtime
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system upcx && useradd --system --gid upcx upcx && mkdir uploads && chown upcx:upcx uploads
COPY --from=build /build/runtime/ ./
# Train on this same JRE: the JVM silently ignores an archive made on another one, so -Xshare:on fails the build instead.
# No database or real credentials are involved; the values only make the production beans load. Production still runs Flyway normally.
RUN java -Xmx512m -XX:+UseSerialGC -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -Dspring.flyway.enabled=false -Dspring.datasource.hikari.initialization-fail-timeout=-1 -Dupcx.upload-dir=/tmp/upcx-cds-uploads -Dupcx.media-storage=r2 -Dupcx.r2.endpoint=https://training.invalid -Dupcx.r2.bucket=training -Dupcx.r2.access-key-id=training -Dupcx.r2.secret-access-key=training -Dupcx.mail-provider=resend -Dupcx.resend-api-key=training -jar app.jar && java -Xshare:on -XX:+UseSerialGC -XX:SharedArchiveFile=app.jsa -cp app.jar -version && rm -rf /tmp/upcx-cds-uploads
USER upcx
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-XX:SharedArchiveFile=app.jsa", "-jar", "app.jar"]
