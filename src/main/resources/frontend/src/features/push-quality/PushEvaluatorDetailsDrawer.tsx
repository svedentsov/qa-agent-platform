import {
  PushButton,
  PushPageState,
} from './PushQualityPlatformUi';
import {
  DetailsDrawer,
  DetailsDrawerPeekHeader,
  Tabs,
} from '../../components';
import {
  ExternalLink,
  Maximize2,
  Minimize2,
} from 'lucide-react';
import React, { useEffect, useRef, useState } from 'react';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import {
  TableItemNavigation,
  type TableItemNavigationAction,
} from '../../components/table';
import type {
  PushGlobalEvaluatorDefinitionSummaryV1,
  PushGlobalEvaluatorVersionSummaryV1,
} from './pushGlobalEvaluatorApi';
import { PushGlobalEvaluatorEditor } from './PushGlobalEvaluatorCatalogPage';
import { PushEvaluatorReviewComments } from './PushEvaluatorReviewComments';
import {
  pushEvaluatorLifecycleLabel,
} from './pushQualityLabels';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { buildPushEvaluatorDetailHref } from './pushEvaluatorRoutes';
import styles from './PushEvaluatorDetailsDrawer.module.css';

export type PushEvaluatorDetailsDrawerProps = {
  open: boolean;
  projectId: string;
  evaluator: Pick<
    PushGlobalEvaluatorDefinitionSummaryV1,
    'evaluatorCode' | 'label' | 'lifecycleState' | 'currentVersionId'
  > | null;
  evaluatorCode: string;
  evaluatorVersionId?: string;
  canManageGlobalCatalog: boolean;
  loading?: boolean;
  previous?: TableItemNavigationAction;
  next?: TableItemNavigationAction;
  restoreFocusTarget?: () => HTMLElement | null;
  onClose: () => boolean | void | Promise<boolean | void>;
  pageHref?: string;
  onOpenPage?: (href: string) => void;
  onEvaluatorVersionChange?: (versionId: string) => void;
  onEvaluatorChanged?: () => void;
  onDirtyChange?: (dirty: boolean) => void;
  profileBindingContent?: React.ReactNode;
};

export const PushEvaluatorDetailsDrawer: React.FC<
  PushEvaluatorDetailsDrawerProps
> = ({
  open,
  projectId,
  evaluator,
  evaluatorCode,
  evaluatorVersionId = '',
  canManageGlobalCatalog,
  loading = false,
  previous,
  next,
  restoreFocusTarget,
  onClose,
  pageHref,
  onOpenPage,
  onEvaluatorVersionChange,
  onEvaluatorChanged,
  onDirtyChange,
  profileBindingContent,
}) => {
  const user = useUserStore(state => state.user);
  const [expanded, setExpanded] = useState(false);
  const [activeTab, setActiveTab] = useState('instruction');
  const [selectedVersion, setSelectedVersion] = useState<
    PushGlobalEvaluatorVersionSummaryV1 | null
  >(null);
  const contentRef = useRef<HTMLElement>(null);
  const title = evaluator?.label || evaluatorCode || 'Описание проверки';
  const detailHref = pageHref ?? buildPushEvaluatorDetailHref({
    projectId,
    evaluatorCode,
    evaluatorVersionId: selectedVersion?.versionId || evaluatorVersionId
      || evaluator?.currentVersionId || '',
    tab: 'definition',
  });

  useEffect(() => {
    if (!open) setExpanded(false);
  }, [open]);

  useEffect(() => {
    setSelectedVersion(null);
    setActiveTab('instruction');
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
        <DetailsDrawerPeekHeader
          title={title}
          metadata={evaluator ? {
            ariaLabel: 'Параметры проверки',
            items: [
              { id: 'code', label: 'Код', value: evaluator.evaluatorCode },
              {
                id: 'lifecycle',
                label: 'Состояние',
                value: pushEvaluatorLifecycleLabel(evaluator.lifecycleState),
              },
              ...(selectedVersion ? [{
                id: 'version',
                label: 'Версия',
                value: `v${selectedVersion.version}`,
              }] : []),
            ],
          } : undefined}
        />
      )}
      ariaLabel={title}
      size="large"
      modalType="non-modal"
      restoreFocusTarget={restoreFocusTarget}
      suppressRestoreFocusRingOnEscape
      variant="peek"
      expanded={expanded}
      headerActions={(
        <>
          {evaluator && (
            <PushQualityNavigationLink
              className={styles.pageLink}
              href={detailHref}
              target="_blank"
              rel="noopener noreferrer"
              aria-label="Открыть страницу проверки"
              title="Открыть страницу проверки"
              onNavigate={onOpenPage ? () => onOpenPage(detailHref) : undefined}
            >
              <ExternalLink size={16} aria-hidden="true" />
              <span className={styles.pageLinkLabel}>Открыть страницу</span>
            </PushQualityNavigationLink>
          )}
          <TableItemNavigation previous={previous} next={next} />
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
        {evaluator && (
          <Tabs
            id="push-evaluator-detail-sections"
            className={styles.tabs}
            ariaLabel="Разделы проверки"
            activeTab={activeTab}
            onChange={setActiveTab}
            tabs={[
              {
                id: 'instruction',
                label: 'Инструкция',
                panel: (
                  <PushGlobalEvaluatorEditor
                    evaluatorCode={evaluator.evaluatorCode}
                    evaluatorVersionId={evaluatorVersionId}
                    surface="drawer"
                    readOnly={!canManageGlobalCatalog}
                    readProjectId={projectId}
                    onEvaluatorVersionChange={onEvaluatorVersionChange}
                    onSelectedVersionSummaryChange={setSelectedVersion}
                    onEvaluatorChanged={onEvaluatorChanged}
                    onDirtyChange={onDirtyChange}
                  />
                ),
              },
              {
                id: 'comments',
                label: 'Комментарии',
                panel: (
                  <PushEvaluatorReviewComments
                    projectId={projectId}
                    evaluatorCode={evaluator.evaluatorCode}
                    observedEvaluatorVersionId={
                      selectedVersion?.versionId || evaluatorVersionId
                    }
                    canCreate={can(user, 'PUSH_QUALITY_ANNOTATE')}
                    active={activeTab === 'comments'}
                  />
                ),
              },
            ]}
          />
        )}
        {profileBindingContent}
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
