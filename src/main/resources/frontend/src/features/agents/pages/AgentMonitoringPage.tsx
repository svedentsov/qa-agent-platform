// Agent Monitoring Page - Main entry point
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

// Default time range: last 24 hours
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
  
  // Get alert count for badge
  const { alerts } = useAgentMetrics({ pollInterval: 30000 });
  const alertCount = alerts?.activeCount || 0;

  const menuItems = [
    {
      key: 'dashboard',
      icon: <DashboardOutlined />,
      label: 'Dashboard',
    },
    {
      key: 'metrics',
      icon: <BarChartOutlined />,
      label: 'Metrics',
    },
    {
      key: 'costs',
      icon: <DollarOutlined />,
      label: 'Costs',
    },
    {
      key: 'alerts',
      icon: <Badge count={alertCount} size="small" offset={[10, 0]}>
        <AlertOutlined />
      </Badge>,
      label: 'Alerts',
    },
    {
      key: 'settings',
      icon: <SettingOutlined />,
      label: 'Settings',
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
          <span>Agent Monitor</span>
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
            {activeTab === 'dashboard' && 'Agent Dashboard'}
            {activeTab === 'metrics' && 'Performance Metrics'}
            {activeTab === 'costs' && 'Cost Analytics'}
            {activeTab === 'alerts' && 'Alert Management'}
            {activeTab === 'settings' && 'Monitoring Settings'}
          </Text>
        </Header>
        <Content style={{ margin: '16px' }}>
          {renderContent()}
        </Content>
      </Layout>
    </Layout>
  );
};

// Wrapper for Cost page to get data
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

// Settings placeholder
const SettingsPage: React.FC = () => {
  return (
    <div style={{ padding: 24 }}>
      <h2>Monitoring Settings</h2>
      <p>Configuration options:</p>
      <ul>
        <li>Data retention period</li>
        <li>Refresh interval</li>
        <li>Notification preferences</li>
        <li>Cost thresholds</li>
      </ul>
    </div>
  );
};

export default AgentMonitoringPage;
