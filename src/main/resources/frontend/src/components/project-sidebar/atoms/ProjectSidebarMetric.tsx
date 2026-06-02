import type { FC } from 'react';
import type { ProjectSidebarMetric as ProjectSidebarMetricModel } from '../types';
import styles from '../styles/ProjectSidebar.module.css';

interface ProjectSidebarMetricProps {
  metric: ProjectSidebarMetricModel;
}

export const ProjectSidebarMetric: FC<ProjectSidebarMetricProps> = ({ metric }) => (
  <span className={styles.metric} title={metric.label} aria-label={`${metric.label}: ${metric.value}`}>
    {metric.icon && <span className={styles.metricIcon} aria-hidden="true">{metric.icon}</span>}
    <span>{metric.value}</span>
  </span>
);
