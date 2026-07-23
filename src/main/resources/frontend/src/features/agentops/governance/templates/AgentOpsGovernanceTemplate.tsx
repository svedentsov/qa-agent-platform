import React from 'react';
import { AppPageHeader } from '../../../../components/fluent/AppPageHeader';
import styles from '../styles/AgentOpsGovernance.module.css';

interface AgentOpsGovernanceTemplateProps {
  title: string;
  subtitle: string;
  meta?: React.ReactNode;
  toolbar?: React.ReactNode;
  hideHeader?: boolean;
  children: React.ReactNode;
}

export const AgentOpsGovernanceTemplate: React.FC<AgentOpsGovernanceTemplateProps> = ({
  title,
  subtitle,
  meta,
  toolbar,
  hideHeader = false,
  children,
}) => {
  return (
    <div
      className={`${styles.page} ${hideHeader ? styles.pageFlush : ''}`}
      data-agentops-governance-page="true"
    >
      {!hideHeader ? (
        <AppPageHeader
          title={title}
          description={subtitle}
          actions={toolbar ? <div className={styles.toolbar}>{toolbar}</div> : undefined}
        >
          {meta ? <div className={styles.pageMeta}>{meta}</div> : null}
        </AppPageHeader>
      ) : null}

      <div className={styles.pageBody} data-agentops-governance-body="true">{children}</div>
    </div>
  );
};
