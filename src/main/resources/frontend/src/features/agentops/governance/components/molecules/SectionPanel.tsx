import React from 'react';
import { Card, Text } from '@fluentui/react-components';
import metricStyles from '../../../metrics/components/MetricsFluent.module.css';

interface SectionPanelProps {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
}

export const SectionPanel: React.FC<SectionPanelProps> = ({ title, subtitle, actions, children }) => (
  <section>
    <Card className={metricStyles.sectionCard}>
      <div className={metricStyles.sectionHeader}>
        <div className={metricStyles.sectionHeading}>
          <Text as="h2" size={400} weight="semibold">{title}</Text>
          {subtitle ? <Text size={200} className={metricStyles.sectionSubtitle}>{subtitle}</Text> : null}
        </div>
        {actions}
      </div>
      {children}
    </Card>
  </section>
);

