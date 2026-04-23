import React from 'react';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface PanelProps {
  title: string;
  subtitle?: string;
  action?: React.ReactNode;
  children: React.ReactNode;
}

export const Panel: React.FC<PanelProps> = ({ title, subtitle, action, children }) => {
  return (
    <section className={styles.panel}>
      <header className={styles.panelHeader}>
        <div>
          <h3 className={styles.panelTitle}>{title}</h3>
          {subtitle && <p className={styles.panelSubtitle}>{subtitle}</p>}
        </div>
        {action && <div>{action}</div>}
      </header>
      <div>{children}</div>
    </section>
  );
};

