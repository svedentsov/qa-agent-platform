# Используем легковесный и безопасный образ с curl
FROM curlimages/curl:latest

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
