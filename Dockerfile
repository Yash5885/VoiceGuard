# Build the dashboard from the committed npm lockfile.
FROM node:22.16.0-bookworm-slim@sha256:048ed02c5fd52e86fda6fbd2f6a76cf0d4492fd6c6fee9e2c463ed5108da0e34 AS frontend
WORKDIR /ui
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# Build using the project's pinned Maven wrapper and Spring Boot parent.
FROM eclipse-temurin:21.0.13.1_2-jdk-jammy@sha256:d8f38a1b0dd10ea48bfdd161614157d29ef6154ca86371446dcd54cadcda8faf AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
COPY --from=frontend /ui/dist/ src/main/resources/static/
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-jammy@sha256:a1f290685211bdddc1bae17d9de360807e6e2c21db84111d9420416786905e9c AS runtime
WORKDIR /app
COPY --from=build /build/target/voiceguard-0.0.1-SNAPSHOT.jar /app/voiceguard.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/voiceguard.jar"]
