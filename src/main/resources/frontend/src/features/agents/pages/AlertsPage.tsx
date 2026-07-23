// Страница управления оповещениями
import React, { useState } from 'react';
import { Button as FluentButton } from '@fluentui/react-components';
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
  Form,
  InputNumber,
  Switch,
  message,
  Popconfirm,
  Badge,
  Alert
} from 'antd';
import { AppDialog } from '../../../components/fluent/AppDialog';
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

// Цвета уровней важности
const getSeverityColor = (severity: Severity): string => {
  switch (severity) {
    case 'CRITICAL': return 'red';
    case 'WARNING': return 'orange';
    case 'INFO': return 'blue';
    default: return 'default';
  }
};

const severityLabels: Record<Severity, string> = {
  CRITICAL: 'Критический',
  WARNING: 'Предупреждение',
  INFO: 'Информация',
};

const statusLabels: Record<AlertStatus, string> = {
  ACTIVE: 'Активно',
  ACKNOWLEDGED: 'Подтверждено',
  RESOLVED: 'Закрыто',
};

// Цвета статусов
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

  // Загружаем правила при открытии страницы.
  React.useEffect(() => {
    loadRules();
  }, []);

  const loadRules = async () => {
    try {
      setRulesLoading(true);
      const data = await agentMetricsApi.getAlertRules();
      setRules(data);
    } catch (error) {
      console.error('Не удалось загрузить правила:', error);
    } finally {
      setRulesLoading(false);
    }
  };

  const handleAcknowledge = async (alertId: string) => {
    try {
      await acknowledgeAlert(alertId);
      message.success('Оповещение подтверждено');
    } catch (error) {
      message.error('Не удалось подтвердить оповещение');
    }
  };

  const handleResolve = async (alertId: string) => {
    try {
      await resolveAlert(alertId);
      message.success('Оповещение закрыто');
    } catch (error) {
      message.error('Не удалось закрыть оповещение');
    }
  };

  const handleCreateRule = async (values: AlertRuleRequest) => {
    try {
      await agentMetricsApi.createAlertRule(values);
      message.success('Правило успешно создано');
      setIsRuleModalOpen(false);
      form.resetFields();
      loadRules();
    } catch (error) {
      message.error('Не удалось создать правило');
    }
  };

  const handleDeleteRule = async (ruleId: string) => {
    try {
      await agentMetricsApi.deleteAlertRule(ruleId);
      message.success('Правило удалено');
      loadRules();
    } catch (error) {
      message.error('Не удалось удалить правило');
    }
  };

  const alertColumns = [
    {
      title: 'Важность',
      dataIndex: 'severity',
      key: 'severity',
      width: 100,
      render: (severity: Severity) => (
        <Tag color={getSeverityColor(severity)}>{severityLabels[severity] ?? severity}</Tag>
      ),
      filters: [
        { text: 'Критический', value: 'CRITICAL' },
        { text: 'Предупреждение', value: 'WARNING' },
        { text: 'Информация', value: 'INFO' },
      ],
      onFilter: (value: string, record: AlertDto) => record.severity === value,
    },
    {
      title: 'Заголовок',
      dataIndex: 'title',
      key: 'title',
      render: (title: string, record: AlertDto) => (
        <div>
          <Text strong>{title}</Text>
          {record.metricName && (
            <div>
              <Text type="secondary" style={{ fontSize: 12 }}>
                {record.metricName}: {record.metricValue} (порог: {record.thresholdValue})
              </Text>
            </div>
          )}
        </div>
      ),
    },
    {
      title: 'Агент',
      dataIndex: 'agentName',
      key: 'agentName',
      width: 150,
      render: (name: string) => name || 'Все агенты',
    },
    {
      title: 'Статус',
      dataIndex: 'status',
      key: 'status',
      width: 120,
      render: (status: AlertStatus) => (
        <Tag color={getStatusColor(status)}>{statusLabels[status] ?? status}</Tag>
      ),
    },
    {
      title: 'Сработало',
      dataIndex: 'triggeredAt',
      key: 'triggeredAt',
      width: 180,
      render: (time: string) => new Date(time).toLocaleString('ru-RU'),
    },
    {
      title: 'Действия',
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
                Подтвердить
              </Button>
              <Button 
                size="small" 
                type="primary"
                onClick={() => handleResolve(record.id)}
              >
                Закрыть
              </Button>
            </>
          )}
          {record.status === 'ACKNOWLEDGED' && (
            <Button 
              size="small" 
              type="primary"
              onClick={() => handleResolve(record.id)}
            >
              Закрыть
            </Button>
          )}
        </Space>
      ),
    },
  ];

  const ruleColumns = [
    {
      title: 'Название',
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
      title: 'Условие',
      key: 'condition',
      render: (_: unknown, record: AlertRuleDto) => (
        <Text>
          {record.metricName} {record.operator} {record.thresholdValue}
        </Text>
      ),
    },
    {
      title: 'Важность',
      dataIndex: 'severity',
      key: 'severity',
      render: (severity: Severity) => (
        <Tag color={getSeverityColor(severity)}>{severityLabels[severity] ?? severity}</Tag>
      ),
    },
    {
      title: 'Включено',
      dataIndex: 'isEnabled',
      key: 'isEnabled',
      render: (enabled: boolean) => (
        <Badge status={enabled ? 'success' : 'default'} text={enabled ? 'Активно' : 'Выключено'} />
      ),
    },
    {
      title: 'Действия',
      key: 'actions',
      render: (_: unknown, record: AlertRuleDto) => (
        <Popconfirm
          title="Удалить это правило?"
          onConfirm={() => handleDeleteRule(record.id)}
          okText="Да"
          cancelText="Нет"
        >
          <Button size="small" danger icon={<DeleteOutlined />} />
        </Popconfirm>
      ),
    },
  ];

  return (
    <div className="alerts-page">
      {/* Строка статистики */}
      <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Активные оповещения"
              value={stats?.active || 0}
              prefix={<AlertOutlined />}
              valueStyle={{ color: '#ff4d4f' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Критические"
              value={stats?.critical || 0}
              prefix={<WarningOutlined />}
              valueStyle={{ color: '#ff4d4f' }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={8}>
          <Card>
            <Statistic
              title="Предупреждения"
              value={stats?.warning || 0}
              prefix={<WarningOutlined />}
              valueStyle={{ color: '#faad14' }}
            />
          </Card>
        </Col>
      </Row>

      {/* Активные оповещения */}
      <Card 
        title="Активные оповещения"
        extra={
          <Space>
            <Select
              placeholder="Фильтр по статусу"
              allowClear
              style={{ width: 150 }}
              value={statusFilter}
              onChange={setStatusFilter}
              options={[
                { label: 'Активно', value: 'ACTIVE' },
                { label: 'Подтверждено', value: 'ACKNOWLEDGED' },
                { label: 'Закрыто', value: 'RESOLVED' },
              ]}
            />
            <Select
              placeholder="Фильтр по важности"
              allowClear
              style={{ width: 150 }}
              value={severityFilter}
              onChange={setSeverityFilter}
              options={[
                { label: 'Критический', value: 'CRITICAL' },
                { label: 'Предупреждение', value: 'WARNING' },
                { label: 'Информация', value: 'INFO' },
              ]}
            />
            <Button icon={<FilterOutlined />}>Еще фильтры</Button>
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

      {/* Правила оповещений */}
      <Card 
        title="Правила оповещений"
        style={{ marginTop: 24 }}
        extra={
          <Button 
            type="primary" 
            icon={<PlusOutlined />}
            onClick={() => setIsRuleModalOpen(true)}
          >
            Создать правило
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

      {/* Модальное окно создания правила */}
      <AppDialog
        title="Создать правило оповещения"
        open={isRuleModalOpen}
        onOpenChange={(open) => {
          if (!open) {
            setIsRuleModalOpen(false);
            form.resetFields();
          }
        }}
        width={600}
        actions={(
          <>
            <FluentButton appearance="secondary" onClick={() => {
              setIsRuleModalOpen(false);
              form.resetFields();
            }}>Отмена</FluentButton>
            <FluentButton appearance="primary" type="submit" form="alert-rule-form">Создать правило</FluentButton>
          </>
        )}
      >
        <Form
          id="alert-rule-form"
          form={form}
          layout="vertical"
          onFinish={handleCreateRule}
        >
          <Form.Item
            name="name"
            label="Название правила"
            rules={[{ required: true, message: 'Введите название правила' }]}
          >
            <Input placeholder="Например: высокая задержка" />
          </Form.Item>

          <Form.Item name="description" label="Описание">
            <Input.TextArea rows={2} placeholder="Необязательное описание" />
          </Form.Item>

          <Row gutter={16}>
            <Col span={12}>
              <Form.Item
                name="metricName"
                label="Метрика"
                rules={[{ required: true, message: 'Выберите метрику' }]}
              >
                <Select
                  placeholder="Выберите метрику"
                  options={[
                    { label: 'Задержка (мс)', value: 'latency' },
                    { label: 'Доля ошибок (%)', value: 'error_rate' },
                    { label: 'Использование токенов', value: 'token_usage' },
                    { label: 'Стоимость ($)', value: 'cost' },
                  ]}
                />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="operator"
                label="Оператор"
                rules={[{ required: true, message: 'Выберите оператор' }]}
              >
                <Select
                  placeholder="Выберите оператор"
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
                label="Порог"
                rules={[{ required: true, message: 'Введите порог' }]}
              >
                <InputNumber style={{ width: '100%' }} placeholder="Например: 5000" />
              </Form.Item>
            </Col>
            <Col span={12}>
              <Form.Item
                name="severity"
                label="Важность"
                rules={[{ required: true, message: 'Выберите важность' }]}
              >
                <Select
                  placeholder="Выберите важность"
                  options={[
                    { label: 'Критический', value: 'CRITICAL' },
                    { label: 'Предупреждение', value: 'WARNING' },
                    { label: 'Информация', value: 'INFO' },
                  ]}
                />
              </Form.Item>
            </Col>
          </Row>

          <Form.Item name="notifyWebsocket" valuePropName="checked">
            <Switch /> <span style={{ marginLeft: 8 }}>Отправлять WebSocket-уведомления</span>
          </Form.Item>

        </Form>
      </AppDialog>
    </div>
  );
};

export default AlertsPage;
