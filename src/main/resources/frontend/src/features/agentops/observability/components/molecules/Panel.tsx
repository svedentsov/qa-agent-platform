import React from 'react';
import metricStyles from '../../../metrics/components/MetricsPlatform.module.css';

interface PanelProps {
  title: string;
  subtitle?: string;
  action?: React.ReactNode;
  children: React.ReactNode;
}

export const Panel: React.FC<PanelProps> = ({ title, subtitle, action, children }) => {
  return (
    <section>
      <div className={metricStyles.sectionCard}>
        <header className={metricStyles.sectionHeader}>
          <div className={metricStyles.sectionHeading}>
            <h2>{title}</h2>
            {subtitle && <p className={metricStyles.sectionSubtitle}>{subtitle}</p>}
          </div>
          {action && <div>{action}</div>}
        </header>
        <div>{children}</div>
      </div>
    </section>
  );
};

