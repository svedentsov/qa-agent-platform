import { useState } from 'react';
import {
  Button,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  MessageBarTitle,
  Text,
} from '@fluentui/react-components';
import { Clock20Regular, Warning20Regular } from '@fluentui/react-icons';
import { AppDetailsDrawer, AppStatusBadge } from '../../../components/fluent';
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
      <MessageBar intent="warning" icon={staleOnly ? <Clock20Regular /> : <Warning20Regular />}>
        <MessageBarBody>
          <MessageBarTitle>{title}</MessageBarTitle>
          {sourceCountLabel}. Учитывайте возможную задержку или неполноту при расследовании.
        </MessageBarBody>
        <MessageBarActions>
          <Button appearance="transparent" onClick={() => setDetailsOpen(true)}>Подробнее</Button>
        </MessageBarActions>
      </MessageBar>

      <AppDetailsDrawer
        open={detailsOpen}
        onOpenChange={setDetailsOpen}
        title="Состояние источников аудита"
        ariaLabel="Технические сведения об источниках аудита"
        size="medium"
      >
        <Text as="p">
          Эти сведения помогают оценить полноту журнала. Внутренние идентификаторы приведены только для диагностики.
        </Text>
        <ul className={styles.sourceHealthList}>
          {unhealthy.map((source) => (
            <li key={source.source}>
              <div>
                <strong>{statusLabel(source.status)}</strong>
                <AppStatusBadge tone={source.status.toUpperCase() === 'STALE' ? 'warning' : 'danger'}>
                  {source.lagSeconds > 0 ? `Задержка ${source.lagSeconds} с` : 'Свежесть не подтверждена'}
                </AppStatusBadge>
              </div>
              <Text size={200}>Идентификатор производителя: <code>{source.source}</code></Text>
            </li>
          ))}
        </ul>
      </AppDetailsDrawer>
    </>
  );
};
