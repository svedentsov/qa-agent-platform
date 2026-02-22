-- V82: Agent Alerts Tables
-- Таблицы для хранения алертов и правил мониторинга агентов

-- Основная таблица алертов
CREATE TABLE agent_alerts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_type VARCHAR(100) NOT NULL,
    severity VARCHAR(50) NOT NULL, -- INFO, WARNING, CRITICAL
    
    -- Связь с агентом
    agent_id VARCHAR(255),
    agent_name VARCHAR(255),
    
    -- Описание
    title VARCHAR(500) NOT NULL,
    message TEXT NOT NULL,
    details JSONB,
    
    -- Метрики, вызвавшие алерт
    metric_name VARCHAR(255),
    metric_value DOUBLE PRECISION,
    threshold_value DOUBLE PRECISION,
    
    -- Статус
    status VARCHAR(50) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE, ACKNOWLEDGED, RESOLVED
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    acknowledged_by VARCHAR(255),
    resolved_at TIMESTAMP WITH TIME ZONE,
    
    -- Временные метки
    triggered_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Индексы для алертов
CREATE INDEX idx_agent_alerts_status ON agent_alerts(status);
CREATE INDEX idx_agent_alerts_severity ON agent_alerts(severity);
CREATE INDEX idx_agent_alerts_agent_id ON agent_alerts(agent_id);
CREATE INDEX idx_agent_alerts_triggered_at ON agent_alerts(triggered_at);

-- Таблица правил алертов
CREATE TABLE alert_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(255) NOT NULL UNIQUE,
    description TEXT,
    
    -- Условие срабатывания
    agent_id VARCHAR(255), -- NULL = все агенты
    metric_name VARCHAR(255) NOT NULL,
    operator VARCHAR(20) NOT NULL, -- GT, GTE, LT, LTE, EQ, NEQ
    threshold_value DOUBLE PRECISION NOT NULL,
    duration_seconds INTEGER NOT NULL DEFAULT 0, -- 0 = мгновенно
    
    -- Настройки алерта
    severity VARCHAR(50) NOT NULL DEFAULT 'WARNING',
    title_template VARCHAR(500),
    message_template TEXT,
    
    -- Каналы уведомлений
    notify_websocket BOOLEAN NOT NULL DEFAULT true,
    notify_email BOOLEAN NOT NULL DEFAULT false,
    email_recipients TEXT[],
    
    -- Статус
    is_enabled BOOLEAN NOT NULL DEFAULT true,
    
    -- Метаданные
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_alert_rules_agent_id ON alert_rules(agent_id);
CREATE INDEX idx_alert_rules_is_enabled ON alert_rules(is_enabled);

-- Таблица истории уведомлений
CREATE TABLE alert_notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    alert_id UUID NOT NULL REFERENCES agent_alerts(id) ON DELETE CASCADE,
    channel VARCHAR(50) NOT NULL, -- WEBSOCKET, EMAIL
    recipient VARCHAR(255),
    status VARCHAR(50) NOT NULL, -- SENT, FAILED
    error_message TEXT,
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_alert_notifications_alert_id ON alert_notifications(alert_id);
CREATE INDEX idx_alert_notifications_sent_at ON alert_notifications(sent_at);

-- Таблица аномалий (для хранения обнаруженных аномалий)
CREATE TABLE agent_anomalies (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id VARCHAR(255) NOT NULL,
    agent_name VARCHAR(255) NOT NULL,
    metric_name VARCHAR(255) NOT NULL,
    
    -- Значения
    current_value DOUBLE PRECISION NOT NULL,
    expected_min DOUBLE PRECISION,
    expected_max DOUBLE PRECISION,
    deviation_percent DOUBLE PRECISION,
    
    -- Статистика
    baseline_mean DOUBLE PRECISION,
    baseline_std_dev DOUBLE PRECISION,
    z_score DOUBLE PRECISION,
    
    -- Тип аномалии
    anomaly_type VARCHAR(100) NOT NULL, -- HIGH_LATENCY, HIGH_ERROR_RATE, HIGH_TOKEN_USAGE, BUDGET_EXCEEDED
    
    -- Статус
    status VARCHAR(50) NOT NULL DEFAULT 'DETECTED', -- DETECTED, INVESTIGATING, CONFIRMED, FALSE_POSITIVE
    
    -- Временные метки
    detected_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_agent_anomalies_agent_id ON agent_anomalies(agent_id);
CREATE INDEX idx_agent_anomalies_status ON agent_anomalies(status);
CREATE INDEX idx_agent_anomalies_detected_at ON agent_anomalies(detected_at);

-- Таблица baseline метрик (для аномалий)
CREATE TABLE agent_baseline_metrics (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_id VARCHAR(255) NOT NULL,
    metric_name VARCHAR(255) NOT NULL,
    
    -- Статистика
    mean_value DOUBLE PRECISION NOT NULL,
    std_dev_value DOUBLE PRECISION NOT NULL,
    min_value DOUBLE PRECISION NOT NULL,
    max_value DOUBLE PRECISION NOT NULL,
    percentile_95 DOUBLE PRECISION,
    percentile_99 DOUBLE PRECISION,
    
    -- Параметры расчета
    sample_count INTEGER NOT NULL DEFAULT 0,
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    
    -- Обновлено
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    
    UNIQUE(agent_id, metric_name, period_start, period_end)
);

CREATE INDEX idx_agent_baseline_metrics_agent_id ON agent_baseline_metrics(agent_id);
