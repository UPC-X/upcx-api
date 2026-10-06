FROM eclipse-temurin:21-jdk AS build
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
