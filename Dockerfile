# Stage 1: Build redesigned Vue 3 + MD3 + LXGW WenKai frontend (platform-independent static bundle)
FROM --platform=$BUILDPLATFORM node:22-alpine AS frontend-builder
WORKDIR /frontend
RUN npm install -g pnpm@12
COPY frontend/package.json frontend/pnpm-lock.yaml frontend/pnpm-workspace.yaml ./
RUN --mount=type=cache,id=legado-pnpm,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile
COPY frontend/ ./
RUN pnpm build

# Stage 2: Build pure-JVM Ktor backend (platform-independent JARs; sqlite-jdbc bundles amd64 + arm64 musl native libs)
FROM --platform=$BUILDPLATFORM gradle:8-jdk21-alpine AS backend-builder
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY gradle/ ./gradle/
COPY core-rhino/build.gradle.kts ./core-rhino/
COPY core-book/build.gradle.kts ./core-book/
COPY server/build.gradle.kts ./server/
COPY core-rhino/ ./core-rhino/
COPY core-book/ ./core-book/
COPY server/ ./server/
RUN --mount=type=cache,id=legado-gradle,target=/home/gradle/.gradle/caches \
    --mount=type=cache,id=legado-gradle-wrapper,target=/home/gradle/.gradle/wrapper \
    gradle :server:installDist --no-daemon -x test

# Stage 3: Minimal non-root JRE 21 runtime
FROM eclipse-temurin:21-jre-alpine
LABEL org.opencontainers.image.source="https://github.com/StarGazer114/legado-web-server" \
      org.opencontainers.image.description="Standalone pure-JVM Legado Web Server with MD3 UI, Android WebDAV sync & offline browser cache" \
      org.opencontainers.image.licenses="GPL-3.0-only"
RUN apk add --no-cache curl tzdata \
    && addgroup -S legado \
    && adduser -S -G legado legado

WORKDIR /app
COPY --from=backend-builder /workspace/server/build/install/server/ /app/
COPY --from=frontend-builder /frontend/dist/ /app/web/

RUN mkdir -p /data /data/fonts \
    && chown -R legado:legado /app /data

USER legado

ENV SERVER_HOST=0.0.0.0 \
    SERVER_PORT=1122 \
    DATA_DIR=/data \
    WEB_DIST_DIR=/app/web \
    AUTH_ENABLED=true \
    AUTH_USERNAME=admin \
    AUTH_PASSWORD=legado123 \
    WEBDAV_SERVER_ENABLED=true \
    WEBDAV_AUTO_IMPORT_BACKUP=true \
    WEBDAV_DEFAULT_DIR=legado \
    TZ=Asia/Shanghai

EXPOSE 1122
VOLUME ["/data"]

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
    CMD curl -fsS http://127.0.0.1:${SERVER_PORT}/api/server/health || exit 1

ENTRYPOINT ["/app/bin/server"]
