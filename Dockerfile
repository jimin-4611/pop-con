# 레이어는 "자주 안 바뀌는 것 → 자주 바뀌는 것" 순서로 쌓는다. 위층이 바뀌지 않으면 Docker가 캐시를 재사용한다.
FROM node:24-bookworm-slim AS frontend
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/public/ public/
COPY frontend/src/ src/
RUN npm run build

# [T-18] Spring HTML과 같은 Vite 빌드에서 만든 해시 파일을 NGINX에 넣는다.
FROM nginx:1.29-alpine AS nginx
COPY --from=frontend /workspace/frontend/dist/assets/ /usr/share/nginx/html/popspot/assets/

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY --chmod=755 gradlew ./
COPY gradle/ gradle/
COPY build.gradle settings.gradle ./
COPY src/ src/
COPY --from=frontend /workspace/frontend/dist/ frontend/dist/
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon bootJar && mv build/libs/*.jar /app.jar
# jar 하나를 라이브러리·로더·우리 코드 층으로 나눠 푼다 (Spring Boot layered jar)
RUN java -Djarmode=tools -jar /app.jar extract --layers --launcher --destination /extracted

FROM eclipse-temurin:21-jre-jammy 
WORKDIR /app
# [공통] 이미지 업로드 폴더. 이름 있는 볼륨은 처음 붙을 때 이 폴더의 소유자를 따르므로 실행 사용자 것으로 만들어 둔다
RUN mkdir -p /app/uploads && chown 10001:10001 /app/uploads
# 거의 안 바뀜: 외부 라이브러리 (수십 MB) → 코드만 고치면 이 층은 그대로 재사용된다
COPY --from=build /extracted/dependencies/ ./
COPY --from=build /extracted/spring-boot-loader/ ./
COPY --from=build /extracted/snapshot-dependencies/ ./
# 자주 바뀜: 우리 코드와 React 빌드 결과물
COPY --from=build /extracted/application/ ./
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
