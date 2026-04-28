import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface KpiTileProps {
  title: string;
  value: string;
  meta?: string;
  active?: boolean;
  history?: number[];
  ariaLabel?: string;
  onClick?: () => void;
}

export const KpiTile: React.FC<KpiTileProps> = ({ title, value, meta, active = false, history = [], ariaLabel, onClick }) => {
  const className = [
    styles.kpiTile,
    onClick ? styles.kpiTileInteractive : '',
    active ? styles.kpiTileActive : '',
  ].filter(Boolean).join(' ');
  const handleKeyDown = (event: React.KeyboardEvent<HTMLElement>) => {
    if (!onClick || (event.key !== 'Enter' && event.key !== ' ')) {
      return;
    }
    event.preventDefault();
    onClick();
  };

  return (
    <article
      className={className}
      role={onClick ? 'button' : undefined}
      tabIndex={onClick ? 0 : undefined}
      aria-label={onClick ? ariaLabel ?? title : undefined}
      aria-pressed={onClick ? active : undefined}
      onClick={onClick}
      onKeyDown={handleKeyDown}
    >
      <h3 className={styles.kpiTitle}>{title}</h3>
      <div className={styles.kpiValue}>{value}</div>
      {history.length > 1 ? (
        <div className={styles.kpiSparkline} aria-hidden="true">
          {history.slice(-12).map((point, index, points) => {
            const max = Math.max(...points, 1);
            const height = Math.max(15, Math.round((point / max) * 100));
            return <span key={`${index}-${point}`} style={{ height: `${height}%` }} />;
          })}
        </div>
      ) : null}
      {meta ? <div className={styles.kpiMeta}>{meta}</div> : null}
    </article>
  );
};
