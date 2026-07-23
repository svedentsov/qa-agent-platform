import React from 'react';
import { Card, Text } from '@fluentui/react-components';
import metricStyles from '../../../metrics/components/MetricsFluent.module.css';

interface PanelProps {
  title: string;
  subtitle?: string;
  action?: React.ReactNode;
  children: React.ReactNode;
}

export const Panel: React.FC<PanelProps> = ({ title, subtitle, action, children }) => {
  return (
    <section>
      <Card className={metricStyles.sectionCard}>
        <header className={metricStyles.sectionHeader}>
          <div className={metricStyles.sectionHeading}>
            <Text as="h2" size={400} weight="semibold">{title}</Text>
            {subtitle && <Text size={200} className={metricStyles.sectionSubtitle}>{subtitle}</Text>}
          </div>
          {action && <div>{action}</div>}
        </header>
        <div>{children}</div>
      </Card>
    </section>
  );
};

