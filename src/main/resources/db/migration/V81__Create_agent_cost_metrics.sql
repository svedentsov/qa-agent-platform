-- V81: Agent Cost Metrics Tables
-- Таблица для хранения агрегированных метрик стоимости по агентам

-- Основная таблица агрегированных метрик стоимости
CREATE TABLE agent_cost_metrics (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id VARCHAR(255) NOT NULL,
    agent_name VARCHAR(255) NOT NULL,
    agent_level VARCHAR(50) NOT NULL,
    model_name VARCHAR(255) NOT NULL,
    
    -- Временные метрики
    execution_count INTEGER NOT NULL DEFAULT 0,
    total_duration_ms BIGINT NOT NULL DEFAULT 0,
    avg_duration_ms DOUBLE PRECISION,
    
    -- Токены
    total_input_tokens BIGINT NOT NULL DEFAULT 0,
    total_output_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    
    -- Стоимость (в USD)
    total_cost_usd DOUBLE PRECISION NOT NULL DEFAULT 0,
    avg_cost_usd DOUBLE PRECISION,
    
    -- Метрики качества
    success_count INTEGER NOT NULL DEFAULT 0,
    failure_count INTEGER NOT NULL DEFAULT 0,
    success_rate DOUBLE PRECISION,
    
    -- Временной период
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    granularity VARCHAR(50) NOT NULL DEFAULT 'daily', -- hourly, daily, weekly, monthly
    
    -- Метаданные
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Индексы для эффективных запросов
CREATE INDEX idx_agent_cost_metrics_agent_id ON agent_cost_metrics(agent_id);
CREATE INDEX idx_agent_cost_metrics_period ON agent_cost_metrics(period_start, period_end);
CREATE INDEX idx_agent_cost_metrics_granularity ON agent_cost_metrics(granularity);
CREATE INDEX idx_agent_cost_metrics_model ON agent_cost_metrics(model_name);

-- Таблица детального лога использования токенов
CREATE TABLE agent_token_usage (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id VARCHAR(255) NOT NULL,
    agent_id VARCHAR(255) NOT NULL,
    agent_name VARCHAR(255) NOT NULL,
    model_name VARCHAR(255) NOT NULL,
    
    -- Токены
    prompt_tokens INTEGER NOT NULL,
    completion_tokens INTEGER NOT NULL,
    total_tokens INTEGER NOT NULL,
    
    -- Стоимость
    input_cost_usd DOUBLE PRECISION NOT NULL,
    output_cost_usd DOUBLE PRECISION NOT NULL,
    total_cost_usd DOUBLE PRECISION NOT NULL,
    
    -- Время
    duration_ms INTEGER NOT NULL,
    
    -- Статус
    status VARCHAR(50) NOT NULL,
    error_message TEXT,
    
    -- Контекст
    request_id VARCHAR(255),
    session_id VARCHAR(255),
    
    -- Временная метка
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Индексы для детального лога
CREATE INDEX idx_agent_token_usage_execution_id ON agent_token_usage(execution_id);
CREATE INDEX idx_agent_token_usage_agent_id ON agent_token_usage(agent_id);
CREATE INDEX idx_agent_token_usage_created_at ON agent_token_usage(created_at);
CREATE INDEX idx_agent_token_usage_model ON agent_token_usage(model_name);

-- Таблица квот и бюджета агентов
CREATE TABLE agent_quotas (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id VARCHAR(255) NOT NULL UNIQUE,
    agent_name VARCHAR(255) NOT NULL,
    
    -- Лимиты
    monthly_token_limit BIGINT NOT NULL DEFAULT 5000000,
    monthly_cost_limit_usd DOUBLE PRECISION NOT NULL DEFAULT 10.0,
    daily_execution_limit INTEGER NOT NULL DEFAULT 1000,
    
    -- Текущее использование
    current_month_tokens BIGINT NOT NULL DEFAULT 0,
    current_month_cost_usd DOUBLE PRECISION NOT NULL DEFAULT 0,
    current_day_executions INTEGER NOT NULL DEFAULT 0,
    
    -- Сброс
    last_reset_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    next_reset_at TIMESTAMP WITH TIME ZONE NOT NULL,
    
    -- Статус
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_agent_quotas_agent_id ON agent_quotas(agent_id);
