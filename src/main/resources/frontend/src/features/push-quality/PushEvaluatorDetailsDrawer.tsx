import {
  PushButton,
  PushFeedbackBanner,
  PushPageState,
  PushText,
} from './PushQualityPlatformUi';
import { DetailsDrawer } from '../../components';
import {
  ArrowDown,
  ArrowUp,
  Maximize2,
  Minimize2,
} from 'lucide-react';
import React, { useEffect, useRef, useState } from 'react';
import type {
  PushGlobalEvaluatorDefinitionSummaryV1,
  PushGlobalEvaluatorVersionSummaryV1,
} from './pushGlobalEvaluatorApi';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import {
  pushEvaluatorLifecycleLabel,
  pushMachineValueLabel,
} from './pushQualityLabels';
import styles from './PushEvaluatorDetailsDrawer.module.css';

type NavigationAction = {
  disabled?: boolean;
  onClick: () => void;
};

export type PushEvaluatorDetailsDrawerProps = {
  open: boolean;
  evaluator: PushGlobalEvaluatorDefinitionSummaryV1 | null;
  evaluatorCode: string;
  evaluatorVersionId?: string;
  canManageGlobalCatalog: boolean;
  loading?: boolean;
  previous?: NavigationAction;
  next?: NavigationAction;
  restoreFocusTarget?: () => HTMLElement | null;
  onClose: () => boolean | void | Promise<boolean | void>;
  onEvaluatorVersionChange?: (versionId: string) => void;
  onEvaluatorChanged?: () => void;
  onDirtyChange?: (dirty: boolean) => void;
};

export const PushEvaluatorDetailsDrawer: React.FC<
  PushEvaluatorDetailsDrawerProps
> = ({
  open,
  evaluator,
  evaluatorCode,
  evaluatorVersionId = '',
  canManageGlobalCatalog,
  loading = false,
  previous,
  next,
  restoreFocusTarget,
  onClose,
  onEvaluatorVersionChange,
  onEvaluatorChanged,
  onDirtyChange,
}) => {
  const [expanded, setExpanded] = useState(false);
  const [selectedVersion, setSelectedVersion] = useState<
    PushGlobalEvaluatorVersionSummaryV1 | null
  >(null);
  const contentRef = useRef<HTMLElement>(null);
  const title = evaluator?.label || evaluatorCode || 'Описание проверки';

  useEffect(() => {
    if (!open) setExpanded(false);
  }, [open]);

  useEffect(() => {
    setSelectedVersion(null);
  }, [evaluatorCode]);

  useEffect(() => {
    const drawerBody = contentRef.current?.closest<HTMLElement>(
      '[data-details-drawer-body="true"]',
    );
    if (drawerBody) drawerBody.scrollTop = 0;
  }, [evaluatorCode]);

  const close = async () => {
    const closed = await onClose();
    if (closed === false) return;
    setExpanded(false);
  };

  return (
    <DetailsDrawer
      open={open}
      onOpenChange={nextOpen => { if (!nextOpen) void close(); }}
      title={(
        <div className={styles.drawerTitle}>
          <PushText
            className={styles.peekTitle}
            title={title}
            weight="semibold"
          >
            {title}
          </PushText>
          {evaluator && (
            <dl
              className={styles.headerParameters}
              aria-label="Параметры проверки"
            >
              <dt>Код</dt>
              <dd>{evaluator.evaluatorCode}</dd>
              <dt>Состояние</dt>
              <dd>{pushEvaluatorLifecycleLabel(evaluator.lifecycleState)}</dd>
              {selectedVersion && (
                <>
                  <dt>Версия</dt>
                  <dd>v{selectedVersion.version}</dd>
                </>
              )}
            </dl>
          )}
        </div>
      )}
      ariaLabel={title}
      size="large"
      modalType="non-modal"
      restoreFocusTarget={restoreFocusTarget}
      suppressRestoreFocusRingOnEscape
      variant="peek"
      expanded={expanded}
      drawerClassName={styles.drawerShell}
      headerActions={(
        <>
          {previous && (
            <PushButton
              appearance="subtle"
              icon={<ArrowUp />}
              aria-label="Предыдущая проверка (K)"
              title="Предыдущая проверка (K)"
              disabled={previous.disabled}
              onClick={previous.onClick}
            />
          )}
          {next && (
            <PushButton
              appearance="subtle"
              icon={<ArrowDown />}
              aria-label="Следующая проверка (J)"
              title="Следующая проверка (J)"
              disabled={next.disabled}
              onClick={next.onClick}
            />
          )}
          <PushButton
            appearance="subtle"
            icon={expanded
              ? <Minimize2 />
              : <Maximize2 />}
            className={styles.expandButton}
            aria-label={expanded ? 'Свернуть панель' : 'Развернуть панель'}
            aria-pressed={expanded}
            title={expanded ? 'Свернуть панель' : 'Развернуть панель'}
            onClick={() => setExpanded(value => !value)}
          />
        </>
      )}
    >
      <section
        ref={contentRef}
        className={styles.content}
        aria-label="Редактор выбранной проверки"
        aria-busy={loading}
        data-evaluator-library-area="editor"
      >
        {loading && !evaluator && (
          <PushPageState kind="loading" title="Загружаем проверку…" />
        )}
        {evaluator && canManageGlobalCatalog && (
          <PushGlobalEvaluatorEditor
            evaluatorCode={evaluator.evaluatorCode}
            evaluatorVersionId={evaluatorVersionId}
            onEvaluatorVersionChange={onEvaluatorVersionChange}
            onSelectedVersionSummaryChange={setSelectedVersion}
            onEvaluatorChanged={onEvaluatorChanged}
            onDirtyChange={onDirtyChange}
          />
        )}
        {evaluator && !canManageGlobalCatalog && (
          <section className={styles.readOnly}>
            <h2>{evaluator.label}</h2>
            <code>{evaluator.evaluatorCode}</code>
            <p>{evaluator.description}</p>
            <dl>
              <div>
                <dt>Группа</dt>
                <dd>{pushMachineValueLabel(evaluator.familyCode)}</dd>
              </div>
              <div>
                <dt>Состояние</dt>
                <dd>{pushEvaluatorLifecycleLabel(evaluator.lifecycleState)}</dd>
              </div>
              <div><dt>Ревизия</dt><dd>{evaluator.definitionRevision}</dd></div>
            </dl>
            <PushFeedbackBanner intent="info" title="Только просмотр">
              Редактирование глобального каталога доступно только
              администратору. В профиле проекта можно выбрать точную версию,
              группу оценки, вес, формулу и справочники.
            </PushFeedbackBanner>
          </section>
        )}
        {!loading && evaluatorCode && !evaluator && (
          <PushPageState
            kind="error"
            title="Проверка не найдена"
            description="Выбранной проверки больше нет в глобальном каталоге. Закройте панель и обновите список."
          />
        )}
      </section>
    </DetailsDrawer>
  );
};

export default PushEvaluatorDetailsDrawer;
