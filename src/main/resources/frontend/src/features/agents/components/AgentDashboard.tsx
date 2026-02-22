// Agent Dashboard Component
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
import { AgentExecutionEvent, ExecutionStatus, Severity } from '../types';

const { Title, Text } = Typography;

// Status color mapping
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

// Severity color mapping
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
        message="Error Loading Dashboard"
        description={error.message}
        type="error"
        showIcon
        action={
          <Button size="small" onClick={refetch}>Retry</Button>
        }
      />
    );
  }

  if (isLoading && !summary) {
    return (
      <div style={{ textAlign: 'center', padding: '50px' }}>
        <Spin size="large" />
        <div style={{ marginTop: 16 }}>Loading agent metrics...</div>
      </div>
    );
  }

  // Combine active executions with real-time events
  const runningEvents = events.filter(e => e.status === 'RUNNING' || e.status === 'STARTED');

  return (
    <div className="agent-dashboard">
      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 24 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>
            <ApiOutlined /> Agent Monitoring
          </Title>
          <Text type="secondary">
            Real-time agent execution dashboard
          </Text>
        </div>
        <Space>
          <Badge 
            status={isConnected ? 'success' : 'error'} 
            text={isConnected ? 'Live' : 'Disconnected'} 
          />
          <Button icon={<ReloadOutlined />} onClick={refetch}>
            Refresh
          </Button>
        </Space>
      </div>

      {/* Stats Cards */}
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
              title="Running Now"
              value={summary?.runningAgents || 0}
              prefix={<RocketOutlined />}
              valueStyle={{ color: '#1890ff' }}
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
              title="Total Cost"
              value={costMetrics?.totalCostUsd || 0}
              precision={4}
              prefix={<DollarOutlined />}
              valueStyle={{ color: '#faad14' }}
            />
          </Card>
        </Col>
      </Row>

      {/* Active Alerts Warning */}
      {alerts && alerts.activeCount > 0 && (
        <Alert
          message={`${alerts.activeCount} Active Alert${alerts.activeCount > 1 ? 's' : ''}`}
          description={`${alerts.criticalCount} critical, ${alerts.warningCount} warnings`}
          type={alerts.criticalCount > 0 ? 'error' : 'warning'}
          showIcon
          icon={<AlertOutlined />}
          style={{ marginBottom: 24 }}
          action={
            <Button size="small" onClick={() => setActiveTab('alerts')}>
              View
            </Button>
          }
        />
      )}

      {/* Tabs */}
      <Card>
        {/* Overview Tab */}
        {activeTab === 'overview' && (
          <Row gutter={[16, 16]}>
            {/* Agent Performance Table */}
            <Col xs={24} lg={16}>
              <Title level={5}>Agent Performance</Title>
              <Table
                dataSource={summary?.agentMetrics || []}
                rowKey="agentId"
                size="small"
                pagination={false}
                columns={[
                  {
                    title: 'Agent',
                    dataIndex: 'agentName',
                    key: 'agentName',
                  },
                  {
                    title: 'Level',
                    dataIndex: 'agentLevel',
                    key: 'agentLevel',
                    render: (level: string) => <Tag>{level}</Tag>,
                  },
                  {
                    title: 'Executions',
                    dataIndex: 'executionCount',
                    key: 'executionCount',
                  },
                  {
                    title: 'Success Rate',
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
                    title: 'Avg Duration',
                    dataIndex: 'avgDurationMs',
                    key: 'avgDurationMs',
                    render: (ms: number) => `${(ms / 1000).toFixed(1)}s`,
                  },
                  {
                    title: 'Cost',
                    dataIndex: 'totalCostUsd',
                    key: 'totalCostUsd',
                    render: (cost: number) => `$${cost.toFixed(4)}`,
                  },
                ]}
              />
            </Col>

            {/* Cost Breakdown */}
            <Col xs={24} lg={8}>
              <Title level={5}>Cost by Agent</Title>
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

            {/* Running Agents Timeline */}
            <Col xs={24}>
              <Title level={5}>
                <ClockCircleOutlined /> Currently Running
              </Title>
              {runningEvents.length === 0 ? (
                <Text type="secondary">No agents currently running</Text>
              ) : (
                <Timeline
                  items={runningEvents.slice(0, 5).map(event => ({
                    color: 'blue',
                    children: (
                      <div>
                        <Text strong>{event.agentName}</Text>
                        <br />
                        <Text type="secondary">
                          {event.currentStep || 'Processing...'} 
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

        {/* Active Tab */}
        {activeTab === 'active' && (
          <Table
            dataSource={activeExecutions}
            rowKey="eventId"
            columns={[
              {
                title: 'Agent',
                dataIndex: 'agentName',
                key: 'agentName',
              },
              {
                title: 'Status',
                dataIndex: 'status',
                key: 'status',
                render: (status: ExecutionStatus) => (
                  <Tag color={getStatusColor(status)}>{status}</Tag>
                ),
              },
              {
                title: 'Progress',
                dataIndex: 'progressPercent',
                key: 'progressPercent',
                render: (progress: number) => (
                  <Progress percent={progress || 0} size="small" />
                ),
              },
              {
                title: 'Current Step',
                dataIndex: 'currentStep',
                key: 'currentStep',
              },
              {
                title: 'Started',
                dataIndex: 'startedAt',
                key: 'startedAt',
                render: (time: string) => new Date(time).toLocaleTimeString(),
              },
            ]}
          />
        )}

        {/* Alerts Tab */}
        {activeTab === 'alerts' && (
          <Table
            dataSource={alerts?.alerts || []}
            rowKey="id"
            columns={[
              {
                title: 'Severity',
                dataIndex: 'severity',
                key: 'severity',
                render: (severity: Severity) => (
                  <Tag color={getSeverityColor(severity)}>{severity}</Tag>
                ),
              },
              {
                title: 'Title',
                dataIndex: 'title',
                key: 'title',
              },
              {
                title: 'Agent',
                dataIndex: 'agentName',
                key: 'agentName',
              },
              {
                title: 'Triggered',
                dataIndex: 'triggeredAt',
                key: 'triggeredAt',
                render: (time: string) => new Date(time).toLocaleString(),
              },
              {
                title: 'Status',
                dataIndex: 'status',
                key: 'status',
                render: (status: string) => (
                  <Tag>{status}</Tag>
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
