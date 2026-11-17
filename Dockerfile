FROM node:24-bookworm-slim AS frontend
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/src/ src/
COPY frontend/public/ public/
RUN npm run build

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY --chmod=755 gradlew ./
COPY gradle/ gradle/
COPY build.gradle settings.gradle ./
COPY src/ src/
COPY --from=frontend /workspace/frontend/dist/ frontend/dist/
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar && mv build/libs/*.jar /app.jar

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /app.jar ./app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
