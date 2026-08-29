import React from 'react';
import { GovernancePageHeader } from '../components/GovernanceSurfaces';
import { useAppHeaderLayout } from '../../../../components/containers/AppHeader';
import { useMetricsSection } from '../../navigation/MetricsSectionShell';
import styles from '../styles/AgentOpsGovernance.module.css';

interface AgentOpsGovernanceTemplateProps {
  title: string;
  subtitle: string;
  meta?: React.ReactNode;
  toolbar?: React.ReactNode;
  toolbarInHeader?: boolean;
  hideHeader?: boolean;
  children: React.ReactNode;
}

export const AgentOpsGovernanceTemplate: React.FC<AgentOpsGovernanceTemplateProps> = ({
  title,
  subtitle,
  meta,
  toolbar,
  toolbarInHeader = false,
  hideHeader = false,
  children,
}) => {
  const isMetricsSection = useMetricsSection();
  const sectionHeaderLayout = useAppHeaderLayout();
  const isCompactSection = isMetricsSection || sectionHeaderLayout.compact === true;
  const headerMeta = meta ? <div className={styles.pageMeta}>{meta}</div> : null;
  const headerToolbar = toolbar ? <div className={styles.toolbar}>{toolbar}</div> : null;
  const compactHeaderActions = isCompactSection && (headerMeta || (toolbarInHeader && toolbar))
    ? (
      <div className={styles.compactHeaderActions}>
        {headerMeta}
        {toolbarInHeader ? toolbar : null}
      </div>
    )
    : null;

  return (
    <div
      className={`${styles.page} ${hideHeader ? styles.pageFlush : ''}`}
      data-agentops-governance-page="true"
    >
      {!hideHeader ? (
        <GovernancePageHeader
          compact={isMetricsSection ? true : undefined}
          sticky={isMetricsSection ? true : undefined}
          title={title}
          description={subtitle}
          actions={compactHeaderActions ?? (!isCompactSection ? headerToolbar : undefined)}
        >
          {!isCompactSection ? headerMeta : null}
        </GovernancePageHeader>
      ) : null}

      <div className={styles.pageBody} data-agentops-governance-body="true">
        {isCompactSection && headerToolbar && !toolbarInHeader ? (
          <div className={styles.metricsPageToolbar} data-metrics-page-toolbar="true">
            {headerToolbar}
          </div>
        ) : null}
        {children}
      </div>
    </div>
  );
};
