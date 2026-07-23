// Cost Analytics Charts Component
import React from 'react';
import { tokens } from '@fluentui/react-components';
import { 
  Card, 
  Row, 
  Col, 
  Typography, 
  Progress, 
  Table, 
  Tag, 
  Space,
  Statistic
} from 'antd';
import { 
  LineChart, 
  Line, 
  XAxis, 
  YAxis, 
  CartesianGrid, 
  Tooltip, 
  ResponsiveContainer,
  PieChart,
  Pie,
  Cell,
  BarChart,
  Bar,
  Legend
} from 'recharts';
import { CostMetricsDto, DailyCost, AgentCostBreakdown } from '../types';

const { Title, Text } = Typography;

// Цвета для графиков
const COLORS = [
  tokens.colorBrandBackground,
  tokens.colorPaletteTealBackground2,
  tokens.colorPaletteMarigoldBackground3,
  tokens.colorPaletteRedBackground3,
  tokens.colorPalettePurpleBackground2,
  tokens.colorPaletteGreenBackground3,
];

const visuallyHiddenStyle: React.CSSProperties = {
  position: 'absolute',
  width: 1,
  height: 1,
  padding: 0,
  margin: -1,
  overflow: 'hidden',
  clip: 'rect(0, 0, 0, 0)',
  whiteSpace: 'nowrap',
  border: 0,
};

interface CostChartsProps {
  costMetrics: CostMetricsDto | null;
  isLoading?: boolean;
}

export const CostCharts: React.FC<CostChartsProps> = ({ costMetrics, isLoading }) => {
  if (!costMetrics) {
    return (
      <Card>
        <Text type="secondary">No cost data available</Text>
      </Card>
    );
  }

  // Prepare data for daily costs chart
  const dailyCostData = costMetrics.dailyCosts?.map(dc => ({
    date: new Date(dc.date).toLocaleDateString('ru-RU', { month: 'short', day: 'numeric' }),
    cost: dc.costUsd,
    tokens: dc.tokens,
    executions: dc.executions,
  })) || [];

  // Prepare data for pie chart (by agent)
  const pieData = costMetrics.costByAgent?.slice(0, 6).map((item, index) => ({
    name: item.agentName,
    value: item.costUsd,
    color: COLORS[index % COLORS.length],
  })) || [];

  // Prepare data for model comparison
  const modelData = Object.entries(costMetrics.costByModel || {}).map(([model, cost]) => ({
    model: model.length > 15 ? model.substring(0, 15) + '...' : model,
    cost: cost,
  })).sort((a, b) => b.cost - a.cost);

  return (
    <div className="cost-charts">
      {/* Top Stats */}
      <Row gutter={[16, 16]} style={{ marginBottom: 24 }}>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Total Cost"
              value={costMetrics.totalCostUsd}
              precision={4}
              prefix="$"
              valueStyle={{ color: tokens.colorPaletteMarigoldForeground2 }}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Total Tokens"
              value={costMetrics.totalTokens}
              precision={0}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Executions"
              value={costMetrics.executionCount}
            />
          </Card>
        </Col>
        <Col xs={24} sm={12} md={6}>
          <Card>
            <Statistic
              title="Avg Cost/Execution"
              value={costMetrics.avgCostPerExecution}
              precision={4}
              prefix="$"
            />
          </Card>
        </Col>
      </Row>

      <Row gutter={[16, 16]}>
        {/* Daily Cost Trend */}
        <Col xs={24} lg={16}>
          <Card title="Cost Trend (Daily)">
            <div role="img" aria-label={`Ежедневный тренд стоимости и запусков: ${dailyCostData.length} периодов.`}>
            <ResponsiveContainer width="100%" height={300}>
              <LineChart data={dailyCostData}>
                <CartesianGrid strokeDasharray="3 3" />
                <XAxis dataKey="date" />
                <YAxis yAxisId="left" orientation="left" tickFormatter={(v) => `$${v.toFixed(2)}`} />
                <YAxis yAxisId="right" orientation="right" />
                <Tooltip 
                  formatter={(value: number, name: string) => {
                    if (name === 'cost') return [`$${value.toFixed(4)}`, 'Cost'];
                    if (name === 'tokens') return [value.toLocaleString(), 'Tokens'];
                    return [value, name];
                  }}
                />
                <Legend />
                <Line 
                  yAxisId="left"
                  type="monotone" 
                  dataKey="cost" 
                  stroke={tokens.colorPaletteMarigoldForeground2}
                  strokeWidth={2}
                  dot={{ fill: tokens.colorPaletteMarigoldForeground2 }}
                  name="Cost ($)"
                  isAnimationActive={false}
                />
                <Line 
                  yAxisId="right"
                  type="monotone" 
                  dataKey="executions" 
                  stroke={tokens.colorBrandForeground1}
                  strokeWidth={2}
                  name="Executions"
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
            </div>
            <table style={visuallyHiddenStyle}>
              <caption>Данные ежедневной стоимости</caption>
              <thead><tr><th>Дата</th><th>Стоимость</th><th>Токены</th><th>Запуски</th></tr></thead>
              <tbody>{dailyCostData.map((point) => <tr key={point.date}><th scope="row">{point.date}</th><td>{point.cost}</td><td>{point.tokens}</td><td>{point.executions}</td></tr>)}</tbody>
            </table>
          </Card>
        </Col>

        {/* Cost by Agent Pie Chart */}
        <Col xs={24} lg={8}>
          <Card title="Стоимость по агентам">
            <div role="img" aria-label={`Распределение стоимости по агентам: ${pieData.map((item) => `${item.name} — $${item.value.toFixed(4)}`).join(', ')}.`}>
            <ResponsiveContainer width="100%" height={300}>
              <PieChart>
                <Pie
                  data={pieData}
                  cx="50%"
                  cy="50%"
                  innerRadius={60}
                  outerRadius={100}
                  paddingAngle={2}
                  dataKey="value"
                  label={({ name, percent }: { name?: string; percent?: number }) => `${name ?? 'Неизвестно'} ${((percent ?? 0) * 100).toFixed(0)}%`}
                  isAnimationActive={false}
                >
                  {pieData.map((entry, index) => (
                    <Cell key={`cell-${index}`} fill={entry.color} />
                  ))}
                </Pie>
                <Tooltip formatter={(value: number) => `$${value.toFixed(4)}`} />
              </PieChart>
            </ResponsiveContainer>
            </div>
          </Card>
        </Col>

        {/* Cost by Model Bar Chart */}
        <Col xs={24}>
          <Card title="Стоимость по моделям">
            <div role="img" aria-label={`Стоимость по ${modelData.length} моделям.`}>
            <ResponsiveContainer width="100%" height={250}>
              <BarChart data={modelData} layout="vertical">
                <CartesianGrid strokeDasharray="3 3" />
                <XAxis type="number" tickFormatter={(v) => `$${v.toFixed(2)}`} />
                <YAxis dataKey="model" type="category" width={150} />
                <Tooltip formatter={(value: number) => `$${value.toFixed(4)}`} />
                <Bar dataKey="cost" fill={tokens.colorPaletteGreenBackground3} name="Стоимость ($)" isAnimationActive={false} />
              </BarChart>
            </ResponsiveContainer>
            </div>
            <table style={visuallyHiddenStyle}>
              <caption>Стоимость по моделям</caption>
              <thead><tr><th>Модель</th><th>Стоимость</th></tr></thead>
              <tbody>{modelData.map((point) => <tr key={point.model}><th scope="row">{point.model}</th><td>{point.cost}</td></tr>)}</tbody>
            </table>
          </Card>
        </Col>

        {/* Detailed Cost Table */}
        <Col xs={24}>
          <Card title="Детальная разбивка стоимости">
            <Table
              dataSource={costMetrics.costByAgent || []}
              rowKey="agentId"
              pagination={false}
              size="small"
              columns={[
                {
                  title: 'Агент',
                  dataIndex: 'agentName',
                  key: 'agentName',
                  render: (name: string, record: AgentCostBreakdown) => (
                    <Space>
                      <Text strong>{name}</Text>
                      <Tag>{record.agentLevel}</Tag>
                    </Space>
                  ),
                },
                {
                  title: 'Запуски',
                  dataIndex: 'executionCount',
                  key: 'executionCount',
                  align: 'right',
                },
                {
                  title: 'Токены',
                  dataIndex: 'tokens',
                  key: 'tokens',
                  align: 'right',
                  render: (tokens: number) => tokens.toLocaleString(),
                },
                {
                  title: 'Стоимость',
                  dataIndex: 'costUsd',
                  key: 'costUsd',
                  align: 'right',
                  render: (cost: number) => `$${cost.toFixed(4)}`,
                },
                {
                  title: '% от общего',
                  dataIndex: 'percentage',
                  key: 'percentage',
                  render: (percent: number) => (
                    <Progress 
                      percent={percent} 
                      size="small" 
                      format={() => `${percent.toFixed(1)}%`}
                    />
                  ),
                },
              ]}
            />
          </Card>
        </Col>
      </Row>
    </div>
  );
};

export default CostCharts;
