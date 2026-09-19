import {ExternalLink} from 'lucide-react';
import type {ProjectDeletionBlocker, ProjectUsageItem} from '../projectTypes';
import {getProjectResourceLabel} from '../projectLabels';
import styles from './ProjectUsageList.module.css';

const COUNT_STATE_LABELS: Record<ProjectUsageItem['countState'], string> = {
  AVAILABLE: 'Доступно',
  NOT_AVAILABLE: 'Нет данных',
  FORBIDDEN: 'Недоступно',
  FAILED: 'Недоступно',
};

const formatCount = (item: ProjectUsageItem): string => (
  item.countState === 'AVAILABLE' && item.count !== null
    ? new Intl.NumberFormat('ru-RU').format(item.count)
    : COUNT_STATE_LABELS[item.countState]
);

export interface ProjectUsageListProps {
  usage: ProjectUsageItem[];
  deletionBlockers?: ProjectDeletionBlocker[];
  onNavigate: (href: string) => void;
}

export const ProjectUsageList = ({usage, deletionBlockers = [], onNavigate}: ProjectUsageListProps) => {
  const visibleUsage = usage.filter((item) => item.visible !== false);

  return (
    <div className={styles.wrapper}>
      {visibleUsage.length > 0 ? (
        <ul className={styles.list} aria-label="Использование проекта">
          {visibleUsage.map((item) => {
            const label = getProjectResourceLabel(item.module, item.label);
            return (
              <li key={item.module} className={styles.item}>
                <div className={styles.itemMain}>
                  <span className={styles.itemLabel}>{label}</span>
                  <span className={styles.itemState}>{COUNT_STATE_LABELS[item.countState]}</span>
                </div>
                <span className={styles.count} aria-label={`${label}: ${formatCount(item)}`}>
                  {formatCount(item)}
                </span>
                {item.href && (
                  <a
                    className={styles.link}
                    href={item.href}
                    aria-label={`Открыть раздел «${label}»`}
                    onClick={(event) => {
                      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
                      event.preventDefault();
                      onNavigate(item.href);
                    }}
                  >
                    Открыть
                    <ExternalLink size={14} aria-hidden="true" />
                  </a>
                )}
              </li>
            );
          })}
        </ul>
      ) : (
        <p className={styles.empty}>Сводка использования недоступна.</p>
      )}

      {deletionBlockers.length > 0 && (
        <div className={styles.blockers} role="status">
          <strong>Удаление недоступно</strong>
          <ul>
            {deletionBlockers.map((blocker) => (
              <li key={blocker.code}>
                {getProjectResourceLabel(blocker.code, blocker.label)}
                {blocker.count !== null && blocker.count !== undefined ? `: ${new Intl.NumberFormat('ru-RU').format(blocker.count)}` : ''}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
};
