# Используем легковесный и безопасный образ с curl
FROM curlimages/curl:8.16.0@sha256:463eaf6072688fe96ac64fa623fe73e1dbe25d8ad6c34404a669ad3ce1f104b6

# Копируем наш скрипт инициализации в контейнер
COPY init-models.sh /init-models.sh

# 1. Временно переключаемся на пользователя root, чтобы иметь права на chmod
USER root

# 2. Устанавливаем JSON-парсер, нормализуем Windows CRLF и делаем скрипт исполняемым.
RUN apk add --no-cache jq \
    && sed -i 's/\r$//' /init-models.sh \
    && chmod +x /init-models.sh

# 3. Возвращаемся к пользователю по умолчанию для безопасного выполнения
USER curl_user

# Указываем скрипт в качестве точки входа
ENTRYPOINT ["/init-models.sh"]
