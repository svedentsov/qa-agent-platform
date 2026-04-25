#!/bin/sh

set -e

# Список моделей для загрузки, разделенных пробелами.
readonly MODELS="gpt-oss:20b mxbai-embed-large"

echo "Ожидание полной готовности Ollama API..."
until curl -sf -o /dev/null http://ollama:11434/api/tags; do
  >&2 echo "Ollama API недоступен - ожидание..."
  sleep 2
done

echo "✅ Ollama API готов. Начало проверки и загрузки моделей..."

# Итерируемся по списку моделей для их последовательной проверки и загрузки.
for model in ${MODELS}; do
    case "${model}" in
        *:*) model_name="${model}" ;;
        *) model_name="${model}:latest" ;;
    esac
    # Проверяем, существует ли модель уже в Ollama, с помощью jq для надежного парсинга JSON.
    if curl -sf http://ollama:11434/api/tags | jq -e ".models[] | select(.name == \"${model_name}\")" > /dev/null; then
        echo "✅ Модель '${model}' уже существует. Пропускаем загрузку."
    else
        echo "🚀 Модель '${model}' не найдена. Запуск загрузки (это может занять несколько минут)..."
        curl --fail http://ollama:11434/api/pull -d "{\"name\": \"${model}\"}" | cat
        echo "✅ Модель '${model}' успешно загружена."
    fi
done

echo "✨ Инициализация всех моделей успешно завершена."
