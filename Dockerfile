# ---- build stage ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests

# ---- runtime stage ----
FROM eclipse-temurin:21-jre
RUN groupadd --system trustdesk && useradd --system --gid trustdesk --uid 1001 trustdesk
WORKDIR /app
COPY --from=build /app/target/trustdesk-*.jar app.jar
COPY data data
ENV TRUSTDESK_DATA_DIR=/app/data
USER trustdesk
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
