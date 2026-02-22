// Metrics Analytics Page
import React, { useState } from 'react';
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
import { AgentMetricItem, ModelMetrics, ExecutionStatus } from '../types';

const { Title, Text } = Typography;
const { RangePicker } = DatePicker;

const { Option } = Select;

// Status color mapping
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
        <Text type="danger">Error loading metrics: {error.message}</Text>
        <Button onClick={refetch} style={{ marginLeft: 16 }}>Retry</Button>
      </Card>
    );
  }

  // Prepare data for execution trend chart
  const executionTrendData = summary?.agentMetrics?.map(agent => ({
    name: agent.agentName,
    executions: agent.executionCount,
    successRate: agent.successRate,
    avgDuration: Math.round(agent.avgDurationMs / 1000), // convert to seconds
  })) || [];

  // Prepare data for performance comparison
  const performanceData = summary?.agentMetrics?.map(agent => ({
    name: agent.agentName.length > 12 ? agent.agentName.substring(0, 12) + '...' : agent.agentName,
    duration: Math.round(agent.avgDurationMs / 1000),
    cost: agent.totalCostUsd,
  })).sort((a, b) => a.duration - b.duration) || [];

  return (
    <div className="metrics-page">
      {/* Filters */}
      <Card style={{ marginBottom: 24 }}>
        <Space wrap>
          <Select
            value={granularity}
            onChange={setGranularity}
            style={{ width: 120 }}
          >
            <Option value="hourly">Hourly</Option>
            <Option value="daily">Daily</Option>
            <Option value="weekly">Weekly</Option>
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
            Refresh
          </Button>
          <Button icon={<DownloadOutlined />}>
            Export
          </Button>
        </Space>
      </Card>

      {isLoading && !summary ? (
        <div style={{ textAlign: 'center', padding: 50 }}>
          <Spin size="large" />
        </div>
      ) : (
        <>
          {/* Summary Stats */}
          <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
            <Col xs={24} sm={12} md={6}>
              <Card>
                <Statistic
                  title="Total Agents"
                  value={summary?.totalAgents || 0}
                  prefix={<ApiOutlined />}
                />
              </Card>
            </Col>
            <Col xs={24} sm={12} md={6}>
              <Card>
                <Statistic
                  title="Total Executions"
                  value={summary?.totalExecutions || 0}
                  prefix={<RocketOutlined />}
                />
              </Card>
            </Col>
            <Col xs={24} sm={12} md={6}>
              <Card>
                <Statistic
                  title="Success Rate"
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
                  title="Avg Duration"
                  value={summary?.avgDurationMs ? (summary.avgDurationMs / 1000).toFixed(1) : 0}
                  suffix="s"
                  prefix={<ClockCircleOutlined />}
                />
              </Card>
            </Col>
          </Row>

          {/* Charts Row 1 */}
          <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
            {/* Execution Comparison */}
            <Col xs={24} lg={12}>
              <Card title="Executions by Agent">
                <ResponsiveContainer width="100%" height={300}>
                  <BarChart data={executionTrendData.slice(0, 8)}>
                    <CartesianGrid strokeDasharray="3 3" />
                    <XAxis dataKey="name" tick={{ fontSize: 10 }} />
                    <YAxis />
                    <Tooltip />
                    <Legend />
                    <Bar dataKey="executions" fill="#1890ff" name="Executions" />
                    <Bar dataKey="successRate" fill="#52c41a" name="Success Rate %" />
                  </BarChart>
                </ResponsiveContainer>
              </Card>
            </Col>

            {/* Performance by Agent */}
            <Col xs={24} lg={12}>
              <Card title="Average Duration by Agent (seconds)">
                <ResponsiveContainer width="100%" height={300}>
                  <BarChart data={performanceData.slice(0, 8)} layout="vertical">
                    <CartesianGrid strokeDasharray="3 3" />
                    <XAxis type="number" />
                    <YAxis dataKey="name" type="category" width={100} tick={{ fontSize: 10 }} />
                    <Tooltip formatter={(value: number) => `${value}s`} />
                    <Bar dataKey="duration" fill="#faad14" name="Avg Duration (s)" />
                  </BarChart>
                </ResponsiveContainer>
              </Card>
            </Col>
          </Row>

          {/* Agent Performance Table */}
          <Card title="Detailed Agent Performance">
            <Table
              dataSource={summary?.agentMetrics || []}
              rowKey="agentId"
              pagination={{ pageSize: 10 }}
              columns={[
                {
                  title: 'Agent',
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
                  title: 'Executions',
                  dataIndex: 'executionCount',
                  key: 'executionCount',
                  align: 'right',
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.executionCount - b.executionCount,
                },
                {
                  title: 'Success Rate',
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
                  title: 'Avg Duration',
                  dataIndex: 'avgDurationMs',
                  key: 'avgDurationMs',
                  align: 'right',
                  render: (ms: number) => `${(ms / 1000).toFixed(1)}s`,
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.avgDurationMs - b.avgDurationMs,
                },
                {
                  title: 'Total Tokens',
                  dataIndex: 'totalTokens',
                  key: 'totalTokens',
                  align: 'right',
                  render: (tokens: number) => tokens.toLocaleString(),
                },
                {
                  title: 'Total Cost',
                  dataIndex: 'totalCostUsd',
                  key: 'totalCostUsd',
                  align: 'right',
                  render: (cost: number) => `$${cost.toFixed(4)}`,
                  sorter: (a: AgentMetricItem, b: AgentMetricItem) => a.totalCostUsd - b.totalCostUsd,
                },
                {
                  title: 'Last Status',
                  dataIndex: 'lastStatus',
                  key: 'lastStatus',
                  render: (status?: ExecutionStatus) => (
                    <Tag color={getStatusColor(status)}>{status || 'N/A'}</Tag>
                  ),
                },
                {
                  title: 'Last Run',
                  dataIndex: 'lastExecutedAt',
                  key: 'lastExecutedAt',
                  render: (time?: string) => time ? new Date(time).toLocaleString('ru-RU') : '-',
                },
              ]}
            />
          </Card>

          {/* Model Performance */}
          {summary?.modelMetrics && Object.keys(summary.modelMetrics).length > 0 && (
            <Card title="Performance by Model" style={{ marginTop: 24 }}>
              <Table
                dataSource={Object.entries(summary.modelMetrics).map(([name, metrics]) => ({
                  modelName: name,
                  ...metrics
                }))}
                rowKey="modelName"
                pagination={false}
                columns={[
                  {
                    title: 'Model',
                    dataIndex: 'modelName',
                    key: 'modelName',
                  },
                  {
                    title: 'Executions',
                    dataIndex: 'executionCount',
                    key: 'executionCount',
                    align: 'right',
                  },
                  {
                    title: 'Avg Duration',
                    dataIndex: 'avgDurationMs',
                    key: 'avgDurationMs',
                    align: 'right',
                    render: (ms: number) => `${(ms / 1000).toFixed(1)}s`,
                  },
                  {
                    title: 'Total Tokens',
                    dataIndex: 'totalTokens',
                    key: 'totalTokens',
                    align: 'right',
                    render: (tokens: number) => tokens.toLocaleString(),
                  },
                  {
                    title: 'Total Cost',
                    dataIndex: 'totalCostUsd',
                    key: 'totalCostUsd',
                    align: 'right',
                    render: (cost: number) => `$${cost.toFixed(4)}`,
                  },
                  {
                    title: 'Cost per 1K tokens',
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
