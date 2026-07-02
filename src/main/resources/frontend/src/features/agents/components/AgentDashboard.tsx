// Компонент панели мониторинга агентов
import React, { useState, useEffect } from 'react';
import { 
  Card, 
  Row, 
  Col, 
  Statistic, 
  Table, 
  Tag, 
  Progress, 
  Badge, 
  Button, 
  Space, 
  Typography,
  Timeline,
  Alert,
  Spin
} from 'antd';
import { 
  ApiOutlined, 
  DollarOutlined, 
  CheckCircleOutlined, 
  WarningOutlined,
  ClockCircleOutlined,
  RocketOutlined,
  AlertOutlined,
  ReloadOutlined
} from '@ant-design/icons';
import { useAgentMetrics } from '../hooks/useAgentMetrics';
import { useAgentEvents } from '../hooks/useAgentEvents';
import { AgentExecutionEvent, AlertStatus, ExecutionStatus, Severity } from '../types';

const { Title, Text } = Typography;

const statusLabels: Record<ExecutionStatus, string> = {
  COMPLETED: 'Завершено',
  FAILED: 'Ошибка',
  RUNNING: 'Выполняется',
  STARTED: 'Запущено',
  QUEUED: 'В очереди',
  TIMEOUT: 'Тайм-аут',
  CANCELLED: 'Отменено',
};

const severityLabels: Record<Severity, string> = {
  CRITICAL: 'Критический',
  WARNING: 'Предупреждение',
  INFO: 'Информация',
};

const alertStatusLabels: Record<AlertStatus, string> = {
  ACTIVE: 'Активно',
  ACKNOWLEDGED: 'Подтверждено',
  RESOLVED: 'Закрыто',
};

// Цвета статусов
const getStatusColor = (status: ExecutionStatus): string => {
  switch (status) {
    case 'COMPLETED': return 'success';
    case 'FAILED': return 'error';
    case 'RUNNING': return 'processing';
    case 'STARTED': return 'blue';
    case 'QUEUED': return 'default';
    case 'TIMEOUT': return 'warning';
    case 'CANCELLED': return 'default';
    default: return 'default';
  }
};

// Цвета уровней важности
const getSeverityColor = (severity: Severity): string => {
  switch (severity) {
    case 'CRITICAL': return 'red';
    case 'WARNING': return 'orange';
    case 'INFO': return 'blue';
    default: return 'default';
  }
};

interface AgentDashboardProps {
  refreshInterval?: number;
}

export const AgentDashboard: React.FC<AgentDashboardProps> = ({ 
  refreshInterval = 30000 
}) => {
  const [activeTab, setActiveTab] = useState<'overview' | 'active' | 'alerts'>('overview');
  
  const { 
    summary, 
    costMetrics, 
    activeExecutions, 
    alerts, 
    isLoading, 
    error, 
    refetch 
  } = useAgentMetrics({ pollInterval: refreshInterval });

  const { events, isConnected } = useAgentEvents({ enabled: true });

  if (error) {
    return (
      <Alert
        message="Ошибка загрузки панели"
        description={error.message}
        type="error"
        showIcon
        action={
          <Button size="small" onClick={refetch}>Повторить</Button>
        }
      />
    );
  }

  if (isLoading && !summary) {
    return (
      <div style={{ textAlign: 'center', padding: '50px' }}>
        <Spin size="large" />
        <div style={{ marginTop: 16 }}>Загрузка метрик агентов...</div>
      </div>
    );
  }

  // Объединяем активные выполнения с событиями реального времени.
  const runningEvents = events.filter(e => e.status === 'RUNNING' || e.status === 'STARTED');

  return (
    <div className="agent-dashboard">
      {/* Заголовок */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>
            <ApiOutlined /> Мониторинг агентов
          </Title>
          <Text type="secondary">
            Панель выполнения агентов в реальном времени
          </Text>
        </div>
        <Space>
          <Badge 
            status={isConnected ? 'success' : 'error'} 
            text={isConnected ? 'Онлайн' : 'Отключено'}
          />
          <Button icon={<ReloadOutlined />} onClick={refetch}>
            Обновить
          </Button>
        </Space>
      </div>

      {/* Карточки статистики */}
      <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Всего агентов"
              value={summary?.totalAgents || 0}
              prefix={<ApiOutlined />}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Выполняются сейчас"
              value={summary?.runningAgents || 0}
              prefix={<RocketOutlined />}
              valueStyle={{ color: '#1890ff' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Доля успеха"
              value={summary?.successRate || 0}
              precision={1}
              suffix="%"
              prefix={<CheckCircleOutlined />}
              valueStyle={{ color: '#52c41a' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Общая стоимость"
              value={costMetrics?.totalCostUsd || 0}
              precision={4}
              prefix={<DollarOutlined />}
              valueStyle={{ color: '#faad14' }}
            />
          </Card>
        </Col>
      </Row>

      {/* Предупреждение об активных оповещениях */}
      {alerts && alerts.activeCount > 0 && (
        <Alert
          message={`Активных оповещений: ${alerts.activeCount}`}
          description={`Критических: ${alerts.criticalCount}, предупреждений: ${alerts.warningCount}`}
          type={alerts.criticalCount > 0 ? 'error' : 'warning'}
          showIcon
          icon={<AlertOutlined />}
          style={{ marginBottom: 24 }}
          action={
            <Button size="small" onClick={() => setActiveTab('alerts')}>
              Посмотреть
            </Button>
          }
        />
      )}

      {/* Вкладки */}
      <Card>
        {/* Вкладка обзора */}
        {activeTab === 'overview' && (
          <Row gutter={[16, 16]}>
            {/* Таблица производительности агентов */}
            <Col xs={24} lg={16}>
              <Title level={5}>Производительность агентов</Title>
              <Table
                dataSource={summary?.agentMetrics || []}
                rowKey="agentId"
                size="small"
                pagination={false}
                columns={[
                  {
                    title: 'Агент',
                    dataIndex: 'agentName',
                    key: 'agentName',
                  },
                  {
                    title: 'Уровень',
                    dataIndex: 'agentLevel',
                    key: 'agentLevel',
                    render: (level: string) => <Tag>{level}</Tag>,
                  },
                  {
                    title: 'Выполнения',
                    dataIndex: 'executionCount',
                    key: 'executionCount',
                  },
                  {
                    title: 'Доля успеха',
                    dataIndex: 'successRate',
                    key: 'successRate',
                    render: (rate: number) => (
                      <Progress 
                        percent={rate} 
                        size="small" 
                        status={rate > 90 ? 'success' : rate > 70 ? 'normal' : 'exception'}
                      />
                    ),
                  },
                  {
                    title: 'Средняя длительность',
                    dataIndex: 'avgDurationMs',
                    key: 'avgDurationMs',
                    render: (ms: number) => `${(ms / 1000).toFixed(1)} с`,
                  },
                  {
                    title: 'Стоимость',
                    dataIndex: 'totalCostUsd',
                    key: 'totalCostUsd',
                    render: (cost: number) => `$${cost.toFixed(4)}`,
                  },
                ]}
              />
            </Col>

            {/* Разбивка стоимости */}
            <Col xs={24} lg={8}>
              <Title level={5}>Стоимость по агентам</Title>
              {costMetrics?.costByAgent?.slice(0, 5).map((item, idx) => (
                <div key={idx} style={{ marginBottom: 12 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                    <Text>{item.agentName}</Text>
                    <Text strong>${item.costUsd.toFixed(4)}</Text>
                  </div>
                  <Progress 
                    percent={item.percentage} 
                    size="small" 
                    showInfo={false}
                  />
                </div>
              ))}
            </Col>

            {/* Таймлайн выполняющихся агентов */}
            <Col xs={24}>
              <Title level={5}>
                <ClockCircleOutlined /> Сейчас выполняются
              </Title>
              {runningEvents.length === 0 ? (
                <Text type="secondary">Сейчас нет выполняющихся агентов</Text>
              ) : (
                <Timeline
                  items={runningEvents.slice(0, 5).map(event => ({
                    color: 'blue',
                    children: (
                      <div>
                        <Text strong>{event.agentName}</Text>
                        <br />
                        <Text type="secondary">
                          {event.currentStep || 'Обработка...'}
                          {event.progressPercent !== undefined && ` - ${event.progressPercent}%`}
                        </Text>
                        {event.progressPercent !== undefined && (
                          <Progress 
                            percent={event.progressPercent} 
                            size="small" 
                            style={{ marginTop: 4, width: 200 }}
                          />
                        )}
                      </div>
                    ),
                  }))}
                />
              )}
            </Col>
          </Row>
        )}

        {/* Вкладка активных выполнений */}
        {activeTab === 'active' && (
          <Table
            dataSource={activeExecutions}
            rowKey="eventId"
            columns={[
              {
                title: 'Агент',
                dataIndex: 'agentName',
                key: 'agentName',
              },
              {
                title: 'Статус',
                dataIndex: 'status',
                key: 'status',
                render: (status: ExecutionStatus) => (
                  <Tag color={getStatusColor(status)}>{statusLabels[status] ?? status}</Tag>
                ),
              },
              {
                title: 'Прогресс',
                dataIndex: 'progressPercent',
                key: 'progressPercent',
                render: (progress: number) => (
                  <Progress percent={progress || 0} size="small" />
                ),
              },
              {
                title: 'Текущий шаг',
                dataIndex: 'currentStep',
                key: 'currentStep',
              },
              {
                title: 'Начато',
                dataIndex: 'startedAt',
                key: 'startedAt',
                render: (time: string) => new Date(time).toLocaleTimeString(),
              },
            ]}
          />
        )}

        {/* Вкладка оповещений */}
        {activeTab === 'alerts' && (
          <Table
            dataSource={alerts?.alerts || []}
            rowKey="id"
            columns={[
              {
                title: 'Важность',
                dataIndex: 'severity',
                key: 'severity',
                render: (severity: Severity) => (
                  <Tag color={getSeverityColor(severity)}>{severityLabels[severity] ?? severity}</Tag>
                ),
              },
              {
                title: 'Заголовок',
                dataIndex: 'title',
                key: 'title',
              },
              {
                title: 'Агент',
                dataIndex: 'agentName',
                key: 'agentName',
              },
              {
                title: 'Сработало',
                dataIndex: 'triggeredAt',
                key: 'triggeredAt',
                render: (time: string) => new Date(time).toLocaleString(),
              },
              {
                title: 'Статус',
                dataIndex: 'status',
                key: 'status',
                render: (status: string) => (
                  <Tag>{alertStatusLabels[status as AlertStatus] ?? status}</Tag>
                ),
              },
            ]}
          />
        )}
      </Card>
    </div>
  );
};

export default AgentDashboard;
