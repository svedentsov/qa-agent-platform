import React from 'react';
import styles from '../styles/AgentOpsGovernance.module.css';

interface AgentOpsGovernanceTemplateProps {
  title: string;
  subtitle: string;
  toolbar?: React.ReactNode;
  hideHeader?: boolean;
  children: React.ReactNode;
}

export const AgentOpsGovernanceTemplate: React.FC<AgentOpsGovernanceTemplateProps> = ({
  title,
  subtitle,
  toolbar,
  hideHeader = false,
  children,
}) => {
  return (
    <div className={`${styles.page} ${hideHeader ? styles.pageFlush : ''}`}>
      {!hideHeader ? (
        <header className={styles.pageHeader}>
          <div className={styles.titleBlock}>
            <h1 className={styles.pageTitle}>{title}</h1>
            <p className={styles.pageSubtitle}>{subtitle}</p>
          </div>
          {toolbar ? <div className={styles.toolbar}>{toolbar}</div> : null}
        </header>
      ) : null}

      {children}
    </div>
  );
};
