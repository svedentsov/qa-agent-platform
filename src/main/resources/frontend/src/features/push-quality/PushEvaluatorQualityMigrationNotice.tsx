import React from 'react';
import { useRouter } from '../../hooks/useRouter';
import { PushFeedbackBanner } from './PushQualityPlatformUi';

const messages: Record<string, string> = {
  LEGACY_ROUTE_MIGRATED: 'Вы открыли канонический evaluator quality workflow. Совместимый контекст старого dashboard сохранён.',
  UNSUPPORTED_PARAMETERS_DROPPED: 'Вы открыли канонический workflow. Неподдерживаемые, demo или synthetic параметры старого dashboard не перенесены.',
};

export const PushEvaluatorQualityMigrationNotice: React.FC = () => {
  const { search } = useRouter();
  const code = new URLSearchParams(search).get('migrationNotice') ?? '';
  const message = messages[code];
  return message ? (
    <PushFeedbackBanner intent="warning" title="Маршрут обновлён">
      {message}
    </PushFeedbackBanner>
  ) : null;
};

export default PushEvaluatorQualityMigrationNotice;
