# Платформа автономных AI-Агентов для SDLC и QA

Настоящий проект представляет собой **промышленную (production-grade) платформу** для интеграции, оркестрации и
эксплуатации автономных AI-агентов в жизненном цикле разработки и обеспечения качества ПО (SDLC & QA). Система
реализована на Spring Boot 3.3+ (WebFlux) и Java 21.

Это не просто RAG-прототип, а комплексное решение, построенное на state-of-the-art архитектурных паттернах, включающее в
себя:

* **Иерархию автономных AI-агентов (L2-L6)**, способных решать задачи от анализа кода до стратегического планирования.
* **Продвинутый, многоступенчатый RAG-конвейер**, реализующий передовые техники для максимальной точности.
* **Динамическую оркестрацию**, позволяющую на лету строить планы выполнения (DAG) для достижения высокоуровневых целей.

Система использует локально развернутые LLM через Ollama, векторную базу данных `pgvector` и графовую базу данных
`Neo4j` для построения графов знаний.

## Ключевые архитектурные принципы

1. **Агент-ориентированная Архитектура:** Иерархия AI-агентов (от L2 до L6) для декомпозиции и переиспользования.
2. **Динамическая Оркестрация (DAG Execution):** AI-планировщик строит граф выполнения (DAG) из доступных агентов для
   достижения цели.
3. **Explainable AI (XAI) & Human-in-the-Loop:** Ключевые компоненты способны объяснять свои действия, а критические
   операции требуют утверждения человеком.
4. **Полный MLOps-цикл для Базы Знаний:** Управление базой знаний по принципам CI/CD, включая мониторинг дрейфа и
   проактивное курирование.

## Архитектурная диаграмма

```mermaid
graph TD
    subgraph "User & External Systems"
        A["Пользователь / API-клиент"]
        B["CI/CD, Jira, GitHub Webhooks"]
    end

    subgraph "rag-app (Spring Boot WebFlux)"
        C["API Gateway / Controllers"]
        D["Универсальный Оркестратор"]
        E["Динамический Планировщик (L4)"]
        F["Исполнитель DAG"]
        G["Реестр AI-Агентов (L2-L3)"]
        H["Продвинутый RAG-конвейер"]
        I["Клиенты Внешних Систем"]
    end

    subgraph "Backend Services"
        J[Ollama LLM]
        K["PostgreSQL / pgvector"]
        M["Neo4j Knowledge Graph"]
    end

    A --> C
    B --> C
    C --> D
    D -- "Цель на естественном языке" --> E
    D -- "Простой RAG-запрос" --> H
    E -- "План (DAG)" --> F
    F --> G
    G --> I
    H --> I
    I --> J
    I --> K
    I --> M
```

## Каталог AI-Агентов

Полный список и описание всех автономных AI-агентов и конвейеров, реализованных в платформе, доступны в файле [AGENTS.md](AGENTS.md).

## Стек технологий

| Категория         | Технология                                   | Назначение                                                        |
|:------------------|:---------------------------------------------|:------------------------------------------------------------------|
| **Core**          | Java 21 & Spring Boot 3.3+ (WebFlux)         | Основной фреймворк и язык.                                        |
| **AI & Agents**   | Spring AI, Ollama, DJL/PyTorch               | Интеграция с LLM, векторными хранилищами, локальными ML-моделями. |
| **Базы Данных**   | PostgreSQL + `pgvector`, Neo4j               | Реляционное, векторное и графовое хранилище.                      |
| **Надежность**    | Resilience4j                                 | Реализация паттернов Circuit Breaker, Retry, TimeLimiter.         |
| **Наблюдаемость** | Actuator, Micrometer, Prometheus             | Мониторинг состояния и сбор метрик.                               |
| **Тестирование**  | JUnit 5, Mockito, Testcontainers, Awaitility | Unit- и интеграционное тестирование.                              |
| **Инструменты**   | JGit, PMD, JavaParser, Playwright            | Анализ кода и UI-автоматизация.                                   |

## Лицензия

**Proprietary License** — Все права защищены.

Этот проект является проприетарным программным обеспечением. Использование, копирование,
модификация, распространение или продажа данного программного обеспечения без
предварительного письменного разрешения автора **запрещены**.

Для получения разрешения на использование свяжитесь с автором:
- GitHub: [@svedentsov](https://github.com/svedentsov)

Полный текст лицензии доступен в файле [LICENSE](LICENSE).

## Быстрый старт

### Предварительные требования

1. **Docker и Docker Compose**
2. **Java 21+ SDK** (для локальной разработки)
3. **Git**

### Запуск и настройка

1. **Клонируйте репозиторий:**
   ```bash
   git clone https://github.com/svedentsov/qa-agent-platform.git
   cd qa-agent-platform
   ```

2. **Запустите всю инфраструктуру:**
   Эта команда соберет Docker-образ приложения и запустит все необходимые сервисы, включая автоматическую загрузку
   LLM-моделей.
   Создайте единый локальный `.env`. Он одновременно используется Docker Compose и Spring Boot/IntelliJ.
   Для базового Compose обязательны следующие секреты:
   ```dotenv
   POSTGRES_SUPERUSER_PASSWORD=replace-with-strong-secret
   APP_DB_MIGRATION_PASSWORD=replace-with-distinct-strong-secret
   APP_DB_RUNTIME_PASSWORD=replace-with-distinct-strong-secret
   APP_DB_AUDIT_QUERY_PASSWORD=replace-with-distinct-strong-secret
   APP_DB_AUDIT_RETENTION_PASSWORD=replace-with-distinct-strong-secret
   APP_AUDIT_CURSOR_HMAC_SECRET=replace-with-at-least-32-byte-secret
   APP_SECURITY_LOGIN_THROTTLE_HMAC_SECRET=replace-with-an-independent-random-32-byte-secret
   APP_INTEGRATIONS_NEO4J_PASSWORD=replace-with-delimiter-safe-hex-or-base64url-secret
   ```
   Затем запустите стек:
   ```bash
   docker compose up --build -d
   ```
   **Внимание:** Первый запуск может занять 10-30 минут для скачивания моделей. Следите за процессом:
   `docker logs -f rag-ollama-init`. Последующие запуски будут быстрыми благодаря идемпотентному скрипту.

3. **Проверьте состояние:**
   ```bash
   curl http://localhost:8080/actuator/health
   ```
   Ожидаемый ответ: `{"status":"UP"}`.

## Использование API

1. **Откройте Swagger UI в браузере:**
   [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)

2. **Используйте эндпоинт `POST /api/v1/workflows/execute` для сложных задач:**
   Этот эндпоинт позволяет задать цель на естественном языке, на основе которой AI-планировщик сам построит и выполнит
   план.

3. **Используйте эндпоинт `POST /api/v1/orchestrator/ask-stream` для RAG-запросов:**
   Этот эндпоинт оптимален для чат-интерфейсов, так как возвращает ответ в потоковом режиме (SSE).
