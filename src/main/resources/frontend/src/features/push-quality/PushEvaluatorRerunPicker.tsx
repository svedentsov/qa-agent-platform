import { useQuery } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import { Modal } from '../../components/Modal';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushSelect,
} from './PushQualityPlatformUi';
import { getPushEvaluatorResultsSummary } from './api';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushErrorText } from './pushQualityLabels';

type Props = {
  runId: string;
  isOpen: boolean;
  initialEvaluatorCode?: string | null;
  onClose: () => void;
  onRun: (evaluatorCode: string) => void;
};

export const PushEvaluatorRerunPicker: React.FC<Props> = ({
  runId,
  isOpen,
  initialEvaluatorCode,
  onClose,
  onRun,
}) => {
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState('');
  const summaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    enabled: isOpen,
    ...pushIdentityQuery,
  });
  const evaluators = useMemo(() => summaryQuery.data?.items ?? [], [
    summaryQuery.data?.items,
  ]);
  const hasSelectedEvaluator = evaluators.some(
    evaluator => evaluator.evaluatorCode === selectedEvaluatorCode,
  );

  useEffect(() => {
    if (isOpen) setSelectedEvaluatorCode(initialEvaluatorCode ?? '');
  }, [initialEvaluatorCode, isOpen]);

  const submit = () => {
    if (!hasSelectedEvaluator || summaryQuery.isPending || summaryQuery.isError) {
      return;
    }
    onRun(selectedEvaluatorCode);
    onClose();
  };

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title="Выбрать тип проверки"
      maxWidth="520px"
      footer={(
        <>
          <PushButton appearance="subtle" onClick={onClose}>
            Отмена
          </PushButton>
          <PushButton
            appearance="primary"
            disabled={!hasSelectedEvaluator || summaryQuery.isPending || summaryQuery.isError}
            onClick={submit}
          >
            Запустить по аудиту
          </PushButton>
        </>
      )}
    >
      <p>
        Повтор выбранного типа проверки будет запущен по всем строкам этого аудита.
      </p>
      {summaryQuery.isPending && (
        <p role="status">Загрузка типов проверок…</p>
      )}
      {summaryQuery.isError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>
            {pushErrorText(
              summaryQuery.error,
              'Не удалось загрузить типы проверок для аудита',
            )}
            {' '}
            <PushButton
              appearance="transparent"
              disabled={summaryQuery.isFetching}
              onClick={() => void summaryQuery.refetch()}
            >
              Повторить
            </PushButton>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {summaryQuery.data && evaluators.length === 0 && (
        <p role="status">В этом аудите не найдены типы проверок.</p>
      )}
      {evaluators.length > 0 && (
        <PushField label="Тип проверки" required>
          <PushSelect
            aria-label="Тип проверки"
            required
            value={selectedEvaluatorCode}
            onChange={(_, data) => setSelectedEvaluatorCode(data.value)}
          >
            <option value="">Выберите тип проверки</option>
            {evaluators.map(evaluator => (
              <option
                key={evaluator.evaluatorCode}
                value={evaluator.evaluatorCode}
              >
                {evaluator.evaluatorName}
              </option>
            ))}
          </PushSelect>
        </PushField>
      )}
    </Modal>
  );
};
