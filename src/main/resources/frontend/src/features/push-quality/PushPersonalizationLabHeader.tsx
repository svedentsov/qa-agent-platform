import React from 'react';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import styles from './PushPersonalizationLabWorkspace.module.css';

export type PushPersonalizationWorkflowStage = {
  id: string;
  label: string;
  detail: string;
  done: boolean;
};

type Props = {
  catalogErrorMessages: string[];
  completedStageCount: number;
  currentStageIndex: number;
  localError: string | null;
  onDismissError: () => void;
  onRetryFailedCatalogs: () => void;
  projectId: string;
  workflowProgress: readonly PushPersonalizationWorkflowStage[];
};

export const PushPersonalizationLabHeader: React.FC<Props> = ({
  catalogErrorMessages,
  completedStageCount,
  currentStageIndex,
  localError,
  onDismissError,
  onRetryFailedCatalogs,
  projectId,
  workflowProgress,
}) => (
  <>
    <header className={styles.intro}>
      <div>
        <h2>Конвейер безопасной персонализации</h2>
        <p>
          Подготовьте защищённый контекст и проверенное действие,
          опубликуйте эксперимент, затем свяжите решение с фактическим
          результатом. Каждый этап использует только данные выбранного
          проекта.
        </p>
      </div>
      <PushStatusBadge
        tone={completedStageCount === workflowProgress.length
          ? 'success'
          : completedStageCount > 0 ? 'informative' : 'neutral'}
      >
        {completedStageCount} из {workflowProgress.length} этапов завершено
      </PushStatusBadge>
    </header>

    <nav className={styles.progressNav} aria-label="Этапы персонализации">
      <ol className={styles.progressList}>
        {workflowProgress.map((stage, index) => {
          const state = stage.done
            ? 'done'
            : index === currentStageIndex ? 'current' : 'upcoming';
          return (
            <li
              key={stage.id}
              className={styles.progressItem}
              data-state={state}
            >
              <a
                className={styles.progressLink}
                href={`#${stage.id}`}
                aria-current={state === 'current' ? 'step' : undefined}
              >
                <span className={styles.progressIndex} aria-hidden="true">
                  {index + 1}
                </span>
                <span className={styles.progressCopy}>
                  <strong>{stage.label}</strong>
                  <small>{stage.detail}</small>
                </span>
              </a>
            </li>
          );
        })}
      </ol>
    </nav>

    {!projectId && (
      <PushFeedbackBanner
        className={styles.resourceBanner}
        intent="warning"
        title="Проект не выбран"
      >
        Выберите проект в списке проектов. Публикация и расчёты привязаны
        к проекту и недоступны без него.
      </PushFeedbackBanner>
    )}

    {catalogErrorMessages.length > 0 && (
      <PushFeedbackBanner
        className={styles.resourceBanner}
        intent="error"
        title="Не удалось обновить рабочие данные"
      >
        <PushFeedbackBody className={styles.bannerContent}>
          <span>{catalogErrorMessages.join(' ')}</span>
          <PushButton
            appearance="transparent"
            onClick={onRetryFailedCatalogs}
            size="small"
          >
            Повторить загрузку
          </PushButton>
        </PushFeedbackBody>
      </PushFeedbackBanner>
    )}

    {localError && (
      <PushFeedbackBanner
        className={styles.resourceBanner}
        intent="error"
        title="Операция не выполнена"
      >
        <PushFeedbackBody className={styles.bannerContent}>
          <span>{localError}</span>
          <PushButton
            appearance="transparent"
            onClick={onDismissError}
            size="small"
          >
            Закрыть сообщение
          </PushButton>
        </PushFeedbackBody>
      </PushFeedbackBanner>
    )}
  </>
);
