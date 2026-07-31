#!/bin/sh

set -eu

readonly GPT_OSS_PULL_REF="${OLLAMA_GPT_OSS_MODEL:-gpt-oss:20b}"
readonly GPT_OSS_MODEL_NAME="${OLLAMA_GPT_OSS_MODEL_NAME:-gpt-oss:20b}"
readonly GPT_OSS_DIGEST="${OLLAMA_GPT_OSS_MODEL_DIGEST:-17052f91a42e97930aa6e28a6c6c06a983e6a58dbb00434885a0cf5313e376f7}"
readonly EMBEDDING_PULL_REF="${OLLAMA_EMBEDDING_MODEL:-mxbai-embed-large}"
readonly EMBEDDING_MODEL_NAME="${OLLAMA_EMBEDDING_MODEL_NAME:-mxbai-embed-large:latest}"
readonly EMBEDDING_DIGEST="${OLLAMA_EMBEDDING_MODEL_DIGEST:-468836162de7f81e041c43663fedbbba921dcea9b9fefea135685a39b2d83dd8}"
readonly CONNECT_TIMEOUT_SECONDS="${OLLAMA_CONNECT_TIMEOUT_SECONDS:-10}"
readonly REQUEST_TIMEOUT_SECONDS="${OLLAMA_REQUEST_TIMEOUT_SECONDS:-30}"
readonly READY_TIMEOUT_SECONDS="${OLLAMA_READY_TIMEOUT_SECONDS:-180}"
readonly PULL_TIMEOUT_SECONDS="${OLLAMA_PULL_TIMEOUT_SECONDS:-7200}"
readonly PULL_LOW_SPEED_LIMIT="${OLLAMA_PULL_LOW_SPEED_LIMIT_BYTES:-1024}"
readonly PULL_LOW_SPEED_TIME="${OLLAMA_PULL_LOW_SPEED_TIME_SECONDS:-120}"

validate_digest() {
    digest="$1"
    label="$2"
    if [ "${#digest}" -ne 64 ]; then
        >&2 echo "${label} digest must contain exactly 64 lowercase hexadecimal characters."
        exit 1
    fi
    case "${digest}" in
        *[!0-9a-f]*)
            >&2 echo "${label} digest must contain only lowercase hexadecimal characters."
            exit 1
            ;;
    esac
}

model_matches() {
    curl --connect-timeout "${CONNECT_TIMEOUT_SECONDS}" \
        --max-time "${REQUEST_TIMEOUT_SECONDS}" \
        --fail --silent --show-error \
        http://ollama:11434/api/tags \
        | jq -e --arg model_name "$1" --arg digest "$2" \
            '.models[]? | select(.name == $model_name and .digest == $digest)' \
            > /dev/null
}

validate_digest "${GPT_OSS_DIGEST}" "GPT-OSS"
validate_digest "${EMBEDDING_DIGEST}" "Embedding"

echo "Ожидание полной готовности Ollama API..."
ready_started_at="$(date +%s)"
until curl --connect-timeout "${CONNECT_TIMEOUT_SECONDS}" \
    --max-time "${REQUEST_TIMEOUT_SECONDS}" \
    --fail --silent --output /dev/null \
    http://ollama:11434/api/tags; do
  ready_now="$(date +%s)"
  if [ $((ready_now - ready_started_at)) -ge "${READY_TIMEOUT_SECONDS}" ]; then
    >&2 echo "Ollama API did not become ready within ${READY_TIMEOUT_SECONDS} seconds."
    exit 1
  fi
  >&2 echo "Ollama API недоступен - ожидание..."
  sleep 2
done

echo "✅ Ollama API готов. Начало проверки и загрузки моделей..."

ensure_model() {
    pull_ref="$1"
    model_name="$2"
    expected_digest="$3"

    # Проверяем, существует ли модель уже в Ollama, с помощью jq для надежного парсинга JSON.
    if model_matches "${model_name}" "${expected_digest}"; then
        echo "✅ Модель '${model_name}' уже существует с ожидаемым digest. Пропускаем загрузку."
    else
        echo "🚀 Модель '${model_name}' не найдена. Запуск загрузки (это может занять несколько минут)..."
        pull_response="$(mktemp)"
        trap 'rm -f "${pull_response}"' EXIT HUP INT TERM
        pull_payload="$(jq -cn --arg name "${pull_ref}" '{name: $name}')"
        curl --connect-timeout "${CONNECT_TIMEOUT_SECONDS}" \
            --max-time "${PULL_TIMEOUT_SECONDS}" \
            --speed-limit "${PULL_LOW_SPEED_LIMIT}" \
            --speed-time "${PULL_LOW_SPEED_TIME}" \
            --fail --silent --show-error \
            -H 'Content-Type: application/json' \
            -o "${pull_response}" \
            http://ollama:11434/api/pull \
            -d "${pull_payload}"
        cat "${pull_response}"
        if jq -e 'select(has("error"))' "${pull_response}" > /dev/null; then
            >&2 echo "Ollama returned an error while pulling '${pull_ref}'."
            exit 1
        fi
        if ! model_matches "${model_name}" "${expected_digest}"; then
            >&2 echo "Model '${model_name}' is absent or has an unexpected digest after pull."
            exit 1
        fi
        rm -f "${pull_response}"
        trap - EXIT HUP INT TERM
        echo "✅ Модель '${model_name}' успешно загружена и проверена."
    fi
}

ensure_model "${GPT_OSS_PULL_REF}" "${GPT_OSS_MODEL_NAME}" "${GPT_OSS_DIGEST}"
ensure_model "${EMBEDDING_PULL_REF}" "${EMBEDDING_MODEL_NAME}" "${EMBEDDING_DIGEST}"

echo "✨ Инициализация всех моделей успешно завершена."
