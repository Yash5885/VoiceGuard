# Build the dashboard from the committed npm lockfile.
FROM node:22.16.0-bookworm-slim AS frontend
WORKDIR /ui
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# Build using the project's pinned Maven wrapper and Spring Boot parent.
FROM eclipse-temurin:21.0.13.1_2-jdk-jammy AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
COPY --from=frontend /ui/dist/ src/main/resources/static/
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-jammy AS runtime
WORKDIR /app
COPY --from=build /build/target/voiceguard-0.0.1-SNAPSHOT.jar /app/voiceguard.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/voiceguard.jar"]
