import React from 'react';
import metricStyles from '../../../metrics/components/MetricsPlatform.module.css';

interface SectionPanelProps {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
}

export const SectionPanel: React.FC<SectionPanelProps> = ({ title, subtitle, actions, children }) => (
  <section className={metricStyles.section} data-section-panel="true" data-section-title={title}>
    <div className={metricStyles.sectionCard}>
      <div className={metricStyles.sectionHeader}>
        <div className={metricStyles.sectionHeading}>
          <h2>{title}</h2>
          {subtitle ? <p className={metricStyles.sectionSubtitle}>{subtitle}</p> : null}
        </div>
        {actions ? <div className={metricStyles.sectionActions}>{actions}</div> : null}
      </div>
      {children}
    </div>
  </section>
);

