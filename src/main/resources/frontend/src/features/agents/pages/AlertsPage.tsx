// Alerts Management Page
import React, { useState } from 'react';
import { 
  Card, 
  Table, 
  Tag, 
  Button, 
  Space, 
  Typography, 
  Row, 
  Col, 
  Statistic, 
  Select, 
  Input,
  Modal,
  Form,
  InputNumber,
  Switch,
  message,
  Popconfirm,
  Badge,
  Alert
} from 'antd';
import { 
  AlertOutlined, 
  CheckCircleOutlined, 
  WarningOutlined, 
  PlusOutlined, 
  DeleteOutlined,
  EditOutlined,
  FilterOutlined
} from '@ant-design/icons';
import { useAlerts } from '../hooks/useAgentMetrics';
import { AlertDto, AlertStatus, Severity, AlertRuleDto } from '../types';
import { agentMetricsApi, AlertRuleRequest } from '../api/agentMetricsApi';

const { Title, Text } = Typography;
const { Search } = Input;

// Severity color mapping
const getSeverityColor = (severity: Severity): string => {
  switch (severity) {
    case 'CRITICAL': return 'red';
    case 'WARNING': return 'orange';
    case 'INFO': return 'blue';
    default: return 'default';
  }
};

// Status color mapping
const getStatusColor = (status: AlertStatus): string => {
  switch (status) {
    case 'ACTIVE': return 'error';
    case 'ACKNOWLEDGED': return 'warning';
    case 'RESOLVED': return 'success';
    default: return 'default';
  }
};

export const AlertsPage: React.FC = () => {
  const [statusFilter, setStatusFilter] = useState<string | undefined>(undefined);
  const [severityFilter, setSeverityFilter] = useState<string | undefined>(undefined);
  const [isRuleModalOpen, setIsRuleModalOpen] = useState(false);
  const [editingRule, setEditingRule] = useState<AlertRuleDto | null>(null);
  const [form] = Form.useForm();
  
  const { 
    alerts, 
    stats, 
    isLoading, 
    acknowledgeAlert, 
    resolveAlert,
    refetch 
  } = useAlerts({ 
    status: statusFilter, 
    severity: severityFilter,
    pollInterval: 15000 
  });

  const [rules, setRules] = useState<AlertRuleDto[]>([]);
  const [rulesLoading, setRulesLoading] = useState(false);

  // Load rules on mount
  React.useEffect(() => {
    loadRules();
  }, []);

  const loadRules = async () => {
    try {
      setRulesLoading(true);
      const data = await agentMetricsApi.getAlertRules();
      setRules(data);
    } catch (error) {
      console.error('Failed to load rules:', error);
    } finally {
      setRulesLoading(false);
    }
  };

  const handleAcknowledge = async (alertId: string) => {
    try {
      await acknowledgeAlert(alertId);
      message.success('Alert acknowledged');
    } catch (error) {
      message.error('Failed to acknowledge alert');
    }
  };

  const handleResolve = async (alertId: string) => {
    try {
      await resolveAlert(alertId);
      message.success('Alert resolved');
    } catch (error) {
      message.error('Failed to resolve alert');
    }
  };

  const handleCreateRule = async (values: AlertRuleRequest) => {
    try {
      await agentMetricsApi.createAlertRule(values);
      message.success('Rule created successfully');
      setIsRuleModalOpen(false);
      form.resetFields();
      loadRules();
    } catch (error) {
      message.error('Failed to create rule');
    }
  };

  const handleDeleteRule = async (ruleId: string) => {
    try {
      await agentMetricsApi.deleteAlertRule(ruleId);
      message.success('Rule deleted');
      loadRules();
    } catch (error) {
      message.error('Failed to delete rule');
    }
  };

  const alertColumns = [
    {
      title: 'Severity',
      dataIndex: 'severity',
      key: 'severity',
      width: 100,
      render: (severity: Severity) => (
        <Tag color={getSeverityColor(severity)}>{severity}</Tag>
      ),
      filters: [
        { text: 'Critical', value: 'CRITICAL' },
        { text: 'Warning', value: 'WARNING' },
        { text: 'Info', value: 'INFO' },
      ],
      onFilter: (value: string, record: AlertDto) => record.severity === value,
    },
    {
      title: 'Title',
      dataIndex: 'title',
      key: 'title',
      render: (title: string, record: AlertDto) => (
        <div>
          <Text strong>{title}</Text>
          {record.metricName && (
            <div>
              <Text type="secondary" style={{ fontSize: 12 }}>
                {record.metricName}: {record.metricValue} (threshold: {record.thresholdValue})
              </Text>
            </div>
          )}
        </div>
      ),
    },
    {
      title: 'Agent',
      dataIndex: 'agentName',
      key: 'agentName',
      width: 150,
      render: (name: string) => name || 'All Agents',
    },
    {
      title: 'Status',
      dataIndex: 'status',
      key: 'status',
      width: 120,
      render: (status: AlertStatus) => (
        <Tag color={getStatusColor(status)}>{status}</Tag>
      ),
    },
    {
      title: 'Triggered',
      dataIndex: 'triggeredAt',
      key: 'triggeredAt',
      width: 180,
      render: (time: string) => new Date(time).toLocaleString('ru-RU'),
    },
    {
      title: 'Actions',
      key: 'actions',
      width: 180,
      render: (_: unknown, record: AlertDto) => (
        <Space>
          {record.status === 'ACTIVE' && (
            <>
              <Button 
                size="small" 
                onClick={() => handleAcknowledge(record.id)}
              >
                Acknowledge
              </Button>
              <Button 
                size="small" 
                type="primary"
                onClick={() => handleResolve(record.id)}
              >
                Resolve
              </Button>
            </>
          )}
          {record.status === 'ACKNOWLEDGED' && (
            <Button 
              size="small" 
              type="primary"
              onClick={() => handleResolve(record.id)}
            >
              Resolve
            </Button>
          )}
        </Space>
      ),
    },
  ];

  const ruleColumns = [
    {
      title: 'Name',
      dataIndex: 'name',
      key: 'name',
      render: (name: string, record: AlertRuleDto) => (
        <Space direction="vertical" size={0}>
          <Text strong>{name}</Text>
          {record.description && (
            <Text type="secondary" style={{ fontSize: 12 }}>
              {record.description}
            </Text>
          )}
        </Space>
      ),
    },
    {
      title: 'Condition',
      key: 'condition',
      render: (_: unknown, record: AlertRuleDto) => (
        <Text>
          {record.metricName} {record.operator} {record.thresholdValue}
        </Text>
      ),
    },
    {
      title: 'Severity',
      dataIndex: 'severity',
      key: 'severity',
      render: (severity: Severity) => (
        <Tag color={getSeverityColor(severity)}>{severity}</Tag>
      ),
    },
    {
      title: 'Enabled',
      dataIndex: 'isEnabled',
      key: 'isEnabled',
      render: (enabled: boolean) => (
        <Badge status={enabled ? 'success' : 'default'} text={enabled ? 'Active' : 'Disabled'} />
      ),
    },
    {
      title: 'Actions',
      key: 'actions',
      render: (_: unknown, record: AlertRuleDto) => (
        <Popconfirm
          title="Delete this rule?"
          onConfirm={() => handleDeleteRule(record.id)}
          okText="Yes"
          cancelText="No"
        >
          <Button size="small" danger icon={<DeleteOutlined />} />
        </Popconfirm>
      ),
    },
  ];

  return (
    <div className="alerts-page">
      {/* Stats Row */}
      <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Active Alerts"
              value={stats?.active || 0}
              prefix={<AlertOutlined />}
              valueStyle={{ color: '#ff4d4f' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Critical"
              value={stats?.critical || 0}
              prefix={<WarningOutlined />}
              valueStyle={{ color: '#ff4d4f' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Warnings"
              value={stats?.warning || 0}
              prefix={<WarningOutlined />}
              valueStyle={{ color: '#faad14' }}
            />
          </Card>
        </Col>
      </Row>

      {/* Active Alerts */}
      <Card 
        title="Active Alerts"
        extra={
          <Space>
            <Select
              placeholder="Filter by status"
              allowClear
              style={{ width: 150 }}
              value={statusFilter}
              onChange={setStatusFilter}
              options={[
                { label: 'Active', value: 'ACTIVE' },
                { label: 'Acknowledged', value: 'ACKNOWLEDGED' },
                { label: 'Resolved', value: 'RESOLVED' },
              ]}
            />
            <Select
              placeholder="Filter by severity"
              allowClear
              style={{ width: 150 }}
              value={severityFilter}
              onChange={setSeverityFilter}
              options={[
                { label: 'Critical', value: 'CRITICAL' },
                { label: 'Warning', value: 'WARNING' },
                { label: 'Info', value: 'INFO' },
              ]}
            />
            <Button icon={<FilterOutlined />}>More Filters</Button>
          </Space>
        }
      >
        <Table
          dataSource={alerts}
          columns={alertColumns}
          rowKey="id"
          loading={isLoading}
          pagination={{ pageSize: 10 }}
        />
      </Card>

      {/* Alert Rules */}
      <Card 
        title="Alert Rules"
        style={{ marginTop: 24 }}
        extra={
          <Button 
            type="primary" 
            icon={<PlusOutlined />}
            onClick={() => setIsRuleModalOpen(true)}
          >
            Create Rule
          </Button>
        }
      >
        <Table
          dataSource={rules}
          columns={ruleColumns}
          rowKey="id"
          loading={rulesLoading}
          pagination={false}
        />
      </Card>

      {/* Create Rule Modal */}
      <Modal
        title="Create Alert Rule"
        open={isRuleModalOpen}
        onCancel={() => {
          setIsRuleModalOpen(false);
          form.resetFields();
        }}
        footer={null}
        width={600}
      >
        <Form
          form={form}
          layout="vertical"
          onFinish={handleCreateRule}
        >
          <Form.Item
            name="name"
            label="Rule Name"
            rules={[{ required: true, message: 'Please enter rule name' }]}
          >
            <Input placeholder="e.g., High Latency Alert" />
          </Form.Item>

          <Form.Item name="description" label="Description">
            <Input.TextArea rows={2} placeholder="Optional description" />
          </Form.Item>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item
                name="metricName"
                label="Metric"
                rules={[{ required: true, message: 'Select metric' }]}
              >
                <Select
                  placeholder="Select metric"
                  options={[
                    { label: 'Latency (ms)', value: 'latency' },
                    { label: 'Error Rate (%)', value: 'error_rate' },
                    { label: 'Token Usage', value: 'token_usage' },
                    { label: 'Cost ($)', value: 'cost' },
                  ]}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="operator"
                label="Operator"
                rules={[{ required: true, message: 'Select operator' }]}
              >
                <Select
                  placeholder="Select operator"
                  options={[
                    { label: '>', value: 'GT' },
                    { label: '>=', value: 'GTE' },
                    { label: '<', value: 'LT' },
                    { label: '<=', value: 'LTE' },
                    { label: '=', value: 'EQ' },
                    { label: '!=', value: 'NEQ' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item
                name="thresholdValue"
                label="Threshold"
                rules={[{ required: true, message: 'Enter threshold' }]}
              >
                <InputNumber style={{ width: '100%' }} placeholder="e.g., 5000" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="severity"
                label="Severity"
                rules={[{ required: true, message: 'Select severity' }]}
              >
                <Select
                  placeholder="Select severity"
                  options={[
                    { label: 'Critical', value: 'CRITICAL' },
                    { label: 'Warning', value: 'WARNING' },
                    { label: 'Info', value: 'INFO' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>

          <Form.Item name="notifyWebsocket" valuePropName="checked">
            <Switch /> <span style={{ marginLeft: 8 }}>Send WebSocket notifications</span>
          </Form.Item>

          <Form.Item>
            <Space>
              <Button type="primary" htmlType="submit">
                Create Rule
              </Button>
              <Button onClick={() => setIsRuleModalOpen(false)}>
                Cancel
              </Button>
            </Space>
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
};

export default AlertsPage;
