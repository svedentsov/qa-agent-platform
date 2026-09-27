import { useState } from 'react';
import { Clock3 } from 'lucide-react';
import { Badge, Button, DetailsDrawer, FeedbackBanner } from '../../../components';
import type { AuditSourceHealth as SourceHealth } from '../api/auditApiTypes';
import styles from '../pages/AuditPage.module.css';

const statusLabel = (status: string): string => {
  switch (status.toUpperCase()) {
    case 'STALE': return 'Отстаёт';
    case 'UNAVAILABLE': return 'Недоступен';
    case 'PARTIAL': return 'Неполные данные';
    case 'UNKNOWN': return 'Не подтверждён';
    default: return status;
  }
};

export const AuditSourceHealth = ({ sources }: { sources: SourceHealth[] }) => {
  const [detailsOpen, setDetailsOpen] = useState(false);
  const unhealthy = sources.filter((source) => source.status.toUpperCase() !== 'CURRENT');
  if (!unhealthy.length) return null;
  const staleOnly = unhealthy.every((source) => source.status.toUpperCase() === 'STALE');
  const unknownOnly = unhealthy.every((source) => source.status.toUpperCase() === 'UNKNOWN');
  const title = staleOnly
    ? 'Данные отстают от источника'
    : unknownOnly ? 'Полнота данных не подтверждена' : 'Результаты могут быть неполными';
  const sourceCountLabel = `${unhealthy.length} ${unhealthy.length === 1 ? 'источник требует' : 'источника требуют'} внимания`;

  return (
    <>
      <FeedbackBanner
        tone="warning"
        title={title}
        body={(
          <span className={styles.sourceWarningBody}>
            {staleOnly && <Clock3 size={16} aria-hidden="true" />}
            <span>{sourceCountLabel}. Учитывайте возможную задержку или неполноту при расследовании.</span>
          </span>
        )}
        actions={<Button variant="ghost" onClick={() => setDetailsOpen(true)}>Подробнее</Button>}
      />

      <DetailsDrawer
        open={detailsOpen}
        onOpenChange={setDetailsOpen}
        title="Состояние источников аудита"
        modalType="modal"
        width="560px"
      >
        <p className={styles.muted}>
          Эти сведения помогают оценить полноту журнала. Внутренние идентификаторы приведены только для диагностики.
        </p>
        <ul className={styles.sourceHealthList}>
          {unhealthy.map((source) => (
            <li key={source.source}>
              <div>
                <strong>{statusLabel(source.status)}</strong>
                <Badge variant={source.status.toUpperCase() === 'STALE' ? 'warning' : 'danger'}>
                  {source.lagSeconds > 0 ? `Задержка ${source.lagSeconds} с` : 'Свежесть не подтверждена'}
                </Badge>
              </div>
              <small>Идентификатор производителя: <code>{source.source}</code></small>
            </li>
          ))}
        </ul>
      </DetailsDrawer>
    </>
  );
};
