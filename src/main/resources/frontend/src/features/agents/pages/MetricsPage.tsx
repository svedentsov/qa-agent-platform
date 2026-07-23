// Страница аналитики метрик
import React, { useState } from 'react';
import { tokens } from '@fluentui/react-components';
import { 
  Card, 
  Row, 
  Col, 
  Statistic, 
  Table, 
  Tag, 
  Progress, 
  Select, 
  DatePicker, 
  Typography,
  Space,
  Button,
  Spin
} from 'antd';
import { 
  LineChart, 
  Line, 
  XAxis, 
  YAxis, 
  CartesianGrid, 
  Tooltip, 
  ResponsiveContainer,
  BarChart,
  Bar,
  Legend,
  AreaChart,
  Area
} from 'recharts';
import { 
  ApiOutlined, 
  CheckCircleOutlined, 
  ClockCircleOutlined, 
  RocketOutlined,
  ReloadOutlined,
  DownloadOutlined
} from '@ant-design/icons';
import { useAgentMetrics } from '../hooks/useAgentMetrics';
import { AgentMetricItem, ExecutionStatus } from '../types';

const { Title, Text } = Typography;
const { RangePicker } = DatePicker;

const { Option } = Select;

const statusLabels: Record<ExecutionStatus, string> = {
  COMPLETED: 'Завершено',
  FAILED: 'Ошибка',
  RUNNING: 'Выполняется',
  STARTED: 'Запущено',
  QUEUED: 'В очереди',
  TIMEOUT: 'Тайм-аут',
  CANCELLED: 'Отменено',
};

// Цвета статусов
const getStatusColor = (status?: ExecutionStatus): string => {
  switch (status) {
    case 'COMPLETED': return 'success';
    case 'FAILED': return 'error';
    case 'RUNNING': return 'processing';
    case 'STARTED': return 'blue';
    default: return 'default';
  }
};

export const MetricsPage: React.FC = () => {
  const [timeRange, setTimeRange] = useState<[string, string]>([
    new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString(),
    new Date().toISOString()
  ]);
  const [granularity, setGranularity] = useState<string>('daily');
  
  const { 
    summary, 
    costMetrics, 
    activeExecutions,
    isLoading, 
    error,
    refetch 
  } = useAgentMetrics({ 
    start: timeRange[0], 
    end: timeRange[1],
    granularity,
    pollInterval: 30000 
  });

  if (error) {
    return (
      <Card>
        <Text type="danger">Ошибка загрузки метрик: {error.message}</Text>
        <Button onClick={refetch} style={{ marginLeft: 16 }}>Повторить</Button>
      </Card>
    );
  }

  // Готовим данные для графика выполнений.
  const executionTrendData = summary?.agentMetrics?.map(agent => ({
    name: agent.agentName,
    executions: agent.executionCount,
    successRate: agent.successRate,
    avgDuration: Math.round(agent.avgDurationMs / 1000), // переводим в секунды
  })) || [];

  // Готовим данные для сравнения производительности.
  const performanceData = summary?.agentMetrics?.map(agent => ({
    name: agent.agentName.length > 12 ? agent.agentName.substring(0, 12) + '...' : agent.agentName,
    duration: Math.round(agent.avgDurationMs / 1000),
    cost: agent.totalCostUsd,
  })).sort((a, b) => a.duration - b.duration) || [];

  return (
    <div className="metrics-page">
      {/* Фильтры */}
      <Card style={{ marginBottom: 24 }}>
        <Space wrap>
          <Select
            value={granularity}
            onChange={setGranularity}
            style={{ width: 120 }}
          >
            <Option value="hourly">По часам</Option>
            <Option value="daily">По дням</Option>
            <Option value="weekly">По неделям</Option>
          </Select>
          <RangePicker 
            showTime
            onChange={(dates) => {
              if (dates && dates[0] && dates[1]) {
                setTimeRange([
                  dates[0].toISOString(),
                  dates[1].toISOString()
                ]);
              }
            }}
          />
          <Button icon={<ReloadOutlined />} onClick={refetch}>
            Обновить
          </Button>
          <Button icon={<DownloadOutlined />}>
            Экспорт
          </Button>
        </Space>
      </Card>

      {isLoading && !summary ? (
        <div style={{ textAlign: 'center', padding: 50 }}>
          <Spin size="large" />
        </div>
      ) : (
        <>
          {/* Сводная статистика */}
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
                  title="Всего выполнений"
                  value={summary?.totalExecutions || 0}
                  prefix={<RocketOutlined />}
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
                  valueStyle={{ color: tokens.colorPaletteGreenForeground1 }}
                />
              </Card>
            </Col>
            <Col xs={24} sm={12} md={6}>
              <Card>
                <Statistic
                  title="Средняя длительность"
                  value={summary?.avgDurationMs ? (summary.avgDurationMs / 1000).toFixed(1) : 0}
                  suffix="s"
                  prefix={<ClockCircleOutlined />}
                />
              </Card>
            </Col>
          </Row>

          {/* Первая строка графиков */}
          <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
            {/* Сравнение выполнений */}
            <Col xs={24} lg={12}>
              <Card title="Выполнения по агентам">
                <div role="img" aria-label={`Выполнения и доля успеха для ${executionTrendData.slice(0, 8).length} агентов. Подробные значения приведены в таблице ниже.`}>
                <ResponsiveContainer width="100%" height={300}>
                  <BarChart data={executionTrendData.slice(0, 8)}>
                    <CartesianGrid strokeDasharray="3 3" />
                    <XAxis dataKey="name" tick={{ fontSize: 10 }} />
                    <YAxis />
                    <Tooltip />
                    <Legend />
                    <Bar dataKey="executions" fill={tokens.colorBrandBackground} name="Выполнения" isAnimationActive={false} />
                    <Bar dataKey="successRate" fill={tokens.colorPaletteGreenBackground3} name="Доля успеха, %" isAnimationActive={false} />
                  </BarChart>
                </ResponsiveContainer>
                </div>
              </Card>
            </Col>

            {/* Производительность по агентам */}
            <Col xs={24} lg={12}>
              <Card title="Средняя длительность по агентам (секунды)">
                <div role="img" aria-label={`Средняя длительность для ${performanceData.slice(0, 8).length} агентов. Подробные значения приведены в таблице ниже.`}>
                <ResponsiveContainer width="100%" height={300}>
                  <BarChart data={performanceData.slice(0, 8)} layout="vertical">
                    <CartesianGrid strokeDasharray="3 3" />
                    <XAxis type="number" />
                    <YAxis dataKey="name" type="category" width={100} tick={{ fontSize: 10 }} />
                    <Tooltip formatter={(value: number) => `${value} с`} />
                    <Bar dataKey="duration" fill={tokens.colorPaletteMarigoldBackground3} name="Средняя длительность (с)" isAnimationActive={false} />
                  </BarChart>
                </ResponsiveContainer>
                </div>
              </Card>
            </Col>
          </Row>

          {/* Таблица производительности агентов */}
          <Card title="Детальная производительность агентов">
            <Table
              dataSource={summary?.agentMetrics || []}
              rowKey="agentId"
              pagination={{ pageSize: 10 }}
              columns={[
                {
                  title: 'Агент',
                  dataIndex: 'agentName',
                  key: 'agentName',
                  render: (name: string, record: AgentMetricItem) => (
                    <Space direction="vertical" size={0}>
                      <Text strong>{name}</Text>
                      <Tag>{record.agentLevel}</Tag>
                    </Space>
                  ),
                },
                {
                  title: 'Выполнения',
                  dataIndex: 'executionCount',
                  key: 'executionCount',
                  align: 'right',
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.executionCount - b.executionCount,
                },
                {
                  title: 'Доля успеха',
                  dataIndex: 'successRate',
                  key: 'successRate',
                  align: 'right',
                  render: (rate: number) => (
                    <Progress 
                      percent={rate} 
                      size="small"
                      status={rate > 90 ? 'success' : rate > 70 ? 'normal' : 'exception'}
                    />
                  ),
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.successRate - b.successRate,
                },
                {
                  title: 'Средняя длительность',
                  dataIndex: 'avgDurationMs',
                  key: 'avgDurationMs',
                  align: 'right',
                  render: (ms: number) => `${(ms / 1000).toFixed(1)} с`,
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.avgDurationMs - b.avgDurationMs,
                },
                {
                  title: 'Всего токенов',
                  dataIndex: 'totalTokens',
                  key: 'totalTokens',
                  align: 'right',
                  render: (tokens: number) => tokens.toLocaleString(),
                },
                {
                  title: 'Общая стоимость',
                  dataIndex: 'totalCostUsd',
                  key: 'totalCostUsd',
                  align: 'right',
                  render: (cost: number) => `$${cost.toFixed(4)}`,
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.totalCostUsd - b.totalCostUsd,
                },
                {
                  title: 'Последний статус',
                  dataIndex: 'lastStatus',
                  key: 'lastStatus',
                  render: (status?: ExecutionStatus) => (
                    <Tag color={getStatusColor(status)}>{status ? (statusLabels[status] ?? status) : 'Нет данных'}</Tag>
                  ),
                },
                {
                  title: 'Последний запуск',
                  dataIndex: 'lastExecutedAt',
                  key: 'lastExecutedAt',
                  render: (time?: string) => time ? new Date(time).toLocaleString('ru-RU') : '-',
                },
              ]}
            />
          </Card>

          {/* Производительность моделей */}
          {summary?.modelMetrics && Object.keys(summary.modelMetrics).length > 0 && (
            <Card title="Производительность по моделям" style={{ marginTop: 24 }}>
              <Table
                dataSource={Object.entries(summary.modelMetrics).map(([name, metrics]) => ({
                  modelName: name,
                  ...metrics
                }))}
                rowKey="modelName"
                pagination={false}
                columns={[
                  {
                    title: 'Модель',
                    dataIndex: 'modelName',
                    key: 'modelName',
                  },
                  {
                    title: 'Выполнения',
                    dataIndex: 'executionCount',
                    key: 'executionCount',
                    align: 'right',
                  },
                  {
                    title: 'Средняя длительность',
                    dataIndex: 'avgDurationMs',
                    key: 'avgDurationMs',
                    align: 'right',
                    render: (ms: number) => `${(ms / 1000).toFixed(1)} с`,
                  },
                  {
                    title: 'Всего токенов',
                    dataIndex: 'totalTokens',
                    key: 'totalTokens',
                    align: 'right',
                    render: (tokens: number) => tokens.toLocaleString(),
                  },
                  {
                    title: 'Общая стоимость',
                    dataIndex: 'totalCostUsd',
                    key: 'totalCostUsd',
                    align: 'right',
                    render: (cost: number) => `$${cost.toFixed(4)}`,
                  },
                  {
                    title: 'Стоимость за 1 тыс. токенов',
                    dataIndex: 'costPer1kTokens',
                    key: 'costPer1kTokens',
                    align: 'right',
                    render: (cost: number) => `$${cost.toFixed(4)}`,
                  },
                ]}
              />
            </Card>
          )}
        </>
      )}
    </div>
  );
};

export default MetricsPage;
