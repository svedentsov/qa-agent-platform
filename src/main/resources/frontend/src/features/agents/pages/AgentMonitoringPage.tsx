// Основная страница мониторинга агентов
import React, { useState } from 'react';
import { Layout, Menu, Badge, Typography } from 'antd';
import { 
  DashboardOutlined, 
  BarChartOutlined, 
  AlertOutlined, 
  SettingOutlined,
  DollarOutlined,
  RobotOutlined
} from '@ant-design/icons';
import { AgentDashboard } from '../components/AgentDashboard';
import { CostCharts } from '../components/CostCharts';
import { MetricsPage } from './MetricsPage';
import { AlertsPage } from './AlertsPage';
import { useAgentMetrics } from '../hooks/useAgentMetrics';

const { Header, Content, Sider } = Layout;
const { Text } = Typography;

type TabKey = 'dashboard' | 'metrics' | 'costs' | 'alerts' | 'settings';

// Диапазон по умолчанию: последние 24 часа.
const getDefaultTimeRange = () => {
  const end = new Date();
  const start = new Date(end.getTime() - 24 * 60 * 60 * 1000);
  return {
    start: start.toISOString(),
    end: end.toISOString(),
  };
};

export const AgentMonitoringPage: React.FC = () => {
  const [activeTab, setActiveTab] = useState<TabKey>('dashboard');
  
  // Получаем количество оповещений для бейджа.
  const { alerts } = useAgentMetrics({ pollInterval: 30000 });
  const alertCount = alerts?.activeCount || 0;

  const menuItems = [
    {
      key: 'dashboard',
      icon: <DashboardOutlined />,
      label: 'Панель',
    },
    {
      key: 'metrics',
      icon: <BarChartOutlined />,
      label: 'Метрики',
    },
    {
      key: 'costs',
      icon: <DollarOutlined />,
      label: 'Стоимость',
    },
    {
      key: 'alerts',
      icon: <Badge count={alertCount} size="small" offset={[10, 0]}>
        <AlertOutlined />
      </Badge>,
      label: 'Оповещения',
    },
    {
      key: 'settings',
      icon: <SettingOutlined />,
      label: 'Настройки',
    },
  ];

  const renderContent = () => {
    const { start, end } = getDefaultTimeRange();

    switch (activeTab) {
      case 'dashboard':
        return <AgentDashboard refreshInterval={30000} />;
      case 'metrics':
        return <MetricsPage />;
      case 'costs':
        return <CostPageWrapper />;
      case 'alerts':
        return <AlertsPage />;
      case 'settings':
        return <SettingsPage />;
      default:
        return <AgentDashboard refreshInterval={30000} />;
    }
  };

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider 
        width={220} 
        theme="dark"
        breakpoint="lg"
        collapsedWidth="0"
      >
        <div style={{ 
          height: 64, 
          display: 'flex', 
          alignItems: 'center', 
          justifyContent: 'center',
          color: 'white',
          fontSize: 18,
          fontWeight: 'bold',
          borderBottom: '1px solid rgba(255,255,255,0.1)',
          gap: 8
        }}>
          <RobotOutlined />
          <span>Мониторинг агентов</span>
        </div>
        <Menu
          theme="dark"
          mode="inline"
          selectedKeys={[activeTab]}
          items={menuItems}
          onClick={({ key }) => setActiveTab(key as TabKey)}
        />
      </Sider>
      <Layout>
        <Header style={{ 
          background: '#fff', 
          padding: '0 24px',
          boxShadow: '0 2px 8px rgba(0,0,0,0.1)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between'
        }}>
          <Text strong style={{ fontSize: 18 }}>
            {activeTab === 'dashboard' && 'Панель агентов'}
            {activeTab === 'metrics' && 'Метрики производительности'}
            {activeTab === 'costs' && 'Аналитика стоимости'}
            {activeTab === 'alerts' && 'Управление оповещениями'}
            {activeTab === 'settings' && 'Настройки мониторинга'}
          </Text>
        </Header>
        <Content style={{ margin: '16px' }}>
          {renderContent()}
        </Content>
      </Layout>
    </Layout>
  );
};

// Обертка страницы стоимости для загрузки данных.
const CostPageWrapper: React.FC = () => {
  const { start, end } = getDefaultTimeRange();
  const { costMetrics, isLoading } = useAgentMetrics({ 
    start, 
    end, 
    granularity: 'daily',
    pollInterval: 30000 
  });
  return <CostCharts costMetrics={costMetrics} isLoading={isLoading} />;
};

// Заглушка настроек.
const SettingsPage: React.FC = () => {
  return (
    <div style={{ padding: 24 }}>
      <h2>Настройки мониторинга</h2>
      <p>Параметры конфигурации:</p>
      <ul>
        <li>Период хранения данных</li>
        <li>Интервал обновления</li>
        <li>Предпочтения уведомлений</li>
        <li>Пороги стоимости</li>
      </ul>
    </div>
  );
};

export default AgentMonitoringPage;
