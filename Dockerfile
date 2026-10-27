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
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system upcx && useradd --system --gid upcx upcx && mkdir uploads && chown upcx:upcx uploads
COPY --from=build /build/target/*.jar app.jar
USER upcx
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
