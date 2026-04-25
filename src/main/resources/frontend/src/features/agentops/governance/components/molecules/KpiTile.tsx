import React from 'react';
import { TinySparkline } from '../atoms/TinySparkline';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface KpiTileProps {
  title: string;
  value: string;
  meta?: string;
  tone?: 'blue' | 'green' | 'orange' | 'red';
  seed?: number;
}

export const KpiTile: React.FC<KpiTileProps> = ({ title, value, meta, tone = 'blue', seed }) => (
  <article className={styles.kpiTile}>
    <h3 className={styles.kpiTitle}>{title}</h3>
    <div className={styles.kpiValue}>{value}</div>
    <div className={styles.kpiMeta}>
      {meta ? <span>{meta}</span> : null}
      <TinySparkline seed={seed} tone={tone} />
    </div>
  </article>
);

