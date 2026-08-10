# syntax=docker/dockerfile:1.7

# =======================================================================================
# ЭТАП 1: BUILDER - Сборка приложения с оптимизированным кешированием Docker-слоев
# =======================================================================================
# Используем официальный образ Gradle с нужной версией JDK для консистентности сборочной среды.
FROM gradle:8.14.3-jdk21@sha256:21bd311ed01360c189b8870c6b6e988199ff10f72d445d02fb39d3cff9da91d7 AS builder

# Устанавливаем рабочую директорию внутри контейнера.
WORKDIR /app

# A clean container otherwise uses Gradle's small default daemon heap and all
# reported CPUs. This project compiles a large Java graph and a Vite bundle, so
# bound parallelism and give the single-use daemon enough heap to avoid GC
# thrashing while still staying well below normal CI/Docker memory limits.
ARG GRADLE_MAX_WORKERS=4
ARG SKIP_FRONTEND_BUILD=false
ENV GRADLE_DOCKER_JVM_ARGS="-Xms256m -Xmx2048m -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8"

# --- ШАГ 1: Копирование файлов сборки и скриптов ---
# Этот слой будет пересобираться ТОЛЬКО при изменении зависимостей или настроек Gradle.
# Это самый редко изменяемый слой, что максимизирует использование кэша Docker.
COPY build.gradle settings.gradle gradle.properties gradle.lockfile ./
COPY gradlew .
COPY gradle ./gradle
# Gradle evaluates architecture/contract/coverage policies while configuring
# even non-verification tasks such as `dependencies`. Keep those immutable
# build inputs in the dependency-cache layer so a clean Docker build is both
# reproducible and independent from files that happen to exist on the host.
COPY config ./config

# --- ШАГ 2: Установка прав и нормализация окончаний строк ---
# 1. chmod +x: Гарантируем, что скрипт является исполняемым внутри Linux.
# 2. sed -i 's/\r$//': Удаляем Windows-символ возврата каретки (\r) из конца строк.
# Это решает проблему "/bin/sh\r: not found", возникающую при сборке из-под Windows.
RUN chmod +x gradlew && sed -i 's/\r$//' gradlew

# --- ШАГ 3: Загрузка зависимостей ---
# Запускаем задачу `dependencies`, чтобы Gradle скачал все зависимости проекта.
# Этот шаг является самым долгим и будет закеширован. Он будет повторно выполнен,
# только если файлы из предыдущих шагов изменились.
RUN --mount=type=cache,id=qa-agent-platform-gradle,target=/home/gradle/.gradle,uid=1000,gid=1000 \
    ./gradlew dependencies --no-daemon --max-workers=${GRADLE_MAX_WORKERS} \
    -Dorg.gradle.jvmargs="${GRADLE_DOCKER_JVM_ARGS}" --stacktrace --info

# --- ШАГ 4: Копирование исходного кода ---
# Копируем исходный код приложения. Этот слой будет пересобираться при каждом
# изменении кода, но предыдущие, более "тяжелые" слои уже будут в кэше.
COPY src ./src

# --- ШАГ 5: Сборка приложения ---
# Собираем финальный JAR-файл. Пропускаем тесты (`-x test`), так как их
# следует запускать в отдельном шаге CI/CD конвейера.
RUN --mount=type=cache,id=qa-agent-platform-gradle,target=/home/gradle/.gradle,uid=1000,gid=1000 \
    --mount=type=cache,id=qa-agent-platform-npm,target=/home/gradle/.npm,uid=1000,gid=1000 \
    ./gradlew bootJar -x test -PskipFrontendBuild=${SKIP_FRONTEND_BUILD} \
    --no-daemon --max-workers=${GRADLE_MAX_WORKERS} \
    -Dorg.gradle.jvmargs="${GRADLE_DOCKER_JVM_ARGS}" --stacktrace

# =======================================================================================
# ЭТАП 2: Финальный, легковесный и безопасный образ для production
# =======================================================================================
# Используем минималистичный образ Eclipse Temurin JRE на базе Ubuntu Jammy.
# Он не содержит компилятора и других инструментов для разработки, что уменьшает
# размер образа и поверхность для атак.
FROM eclipse-temurin:21-jre-jammy@sha256:d63bd8d9b171999cbed8576f2c76e874dd4856791a358536e5c4d407e77edc13

WORKDIR /app

# --- Повышение безопасности: создаем пользователя с ограниченными правами ---
# Запуск приложения от имени non-root пользователя является критически важной
# мерой безопасности для минимизации ущерба в случае компрометации приложения.
RUN groupadd --system --gid 1000 appgroup \
    && useradd --system --uid 1000 --gid appgroup appuser \
    && mkdir -p /app/state/uploads \
        /app/state/runtime-artifacts \
        /app/state/audit-exports \
        /app/state/agent-workspace \
        /app/state/logs \
    && ln -s /app/state/uploads /app/uploads \
    && ln -s /app/state/runtime-artifacts /app/runtime-artifacts \
    && ln -s /app/state/audit-exports /app/audit-exports \
    && ln -s /app/state/logs /app/logs \
    && chown -R appuser:appgroup /app/state

# Копируем собранный JAR-файл бэкенда из этапа сборки. Используем явное имя файла.
COPY --from=builder /app/build/libs/app.jar app.jar

# Устанавливаем владельца для файлов приложения.
RUN chown appuser:appgroup app.jar

# Переключаемся на пользователя с ограниченными правами.
# Все последующие команды будут выполняться от его имени.
USER appuser

# Указываем порт, который будет слушать приложение.
EXPOSE 8080

# Запускаем приложение. Используем формат exec form `[]`, который является
# предпочтительным для ENTRYPOINT и позволяет корректно обрабатывать сигналы ОС.
ENTRYPOINT ["java", "-jar", "app.jar"]
