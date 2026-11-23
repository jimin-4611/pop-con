# 레이어는 "자주 안 바뀌는 것 → 자주 바뀌는 것" 순서로 쌓는다 (메인 앱 Dockerfile과 같은 방식)
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace
COPY --chmod=755 gradlew ./
COPY gradle/ gradle/
COPY build.gradle settings.gradle ./
COPY src/ src/
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar && mv build/libs/*.jar /app.jar
RUN java -Djarmode=tools -jar /app.jar extract --layers --launcher --destination /extracted

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
COPY --from=build /extracted/application/ ./
USER 10001:10001
EXPOSE 8081 8082
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
