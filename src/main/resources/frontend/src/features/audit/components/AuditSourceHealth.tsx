import { AlertTriangle, Clock3 } from 'lucide-react';
import type { AuditSourceHealth as SourceHealth } from '../api/auditApiTypes';
import styles from '../pages/AuditPage.module.css';

export const AuditSourceHealth = ({ sources }: { sources: SourceHealth[] }) => {
  const unhealthy = sources.filter((source) => source.status.toUpperCase() !== 'CURRENT');
  if (!unhealthy.length) return null;
  const staleOnly = unhealthy.every((source) => source.status.toUpperCase() === 'STALE');
  const unknownOnly = unhealthy.every((source) => source.status.toUpperCase() === 'UNKNOWN');
  const Icon = staleOnly ? Clock3 : AlertTriangle;
  return (
    <div className={staleOnly ? styles.staleBanner : styles.partialBanner} role="status">
      <Icon size={18} aria-hidden="true" />
      <div>
        <strong>{staleOnly
          ? 'Данные отстают от источника'
          : unknownOnly ? 'Полнота данных не подтверждена' : 'Результаты могут быть неполными'}</strong>
        <p>
          {unhealthy.map((source) => `${source.source}: ${source.status.toLowerCase()} (${source.lagSeconds} с)`).join('; ')}.
          {' '}Учитывайте это при расследовании.
        </p>
      </div>
    </div>
  );
};
