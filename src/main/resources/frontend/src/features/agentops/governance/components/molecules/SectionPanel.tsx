import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface SectionPanelProps {
  title: string;
  subtitle?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
}

export const SectionPanel: React.FC<SectionPanelProps> = ({ title, subtitle, actions, children }) => (
  <section className={styles.panel}>
    <div className={styles.panelHeader}>
      <div>
        <h2 className={styles.panelTitle}>{title}</h2>
        {subtitle ? <p className={styles.panelSubtitle}>{subtitle}</p> : null}
      </div>
      {actions}
    </div>
    {children}
  </section>
);

