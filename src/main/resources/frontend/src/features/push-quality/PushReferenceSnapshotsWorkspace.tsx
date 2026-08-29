import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
} from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import type { ContextMenuItem } from '../../components/menu';
import type { ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushReferenceSnapshot,
  listPushEvaluationProjects,
  listPushReferenceSnapshots,
  publishPushReferenceSnapshot,
} from './api';
import { PushDataTable } from './PushDataTable';
import { PushAsyncState } from './PushAsyncState';
import type {
  PushReferenceSnapshotPayload,
  PushReferenceSnapshotSummary,
} from './types';
import { pushErrorText } from './pushQualityLabels';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushQualityPage.module.css';

const DAY_MS = 24 * 60 * 60 * 1000;

const toLocalInput = (value: Date): string => {
  const offset = value.getTimezoneOffset() * 60_000;
  return new Date(value.getTime() - offset).toISOString().slice(0, 16);
};

const initialPayload = (): PushReferenceSnapshotPayload => ({
  schemaVersion: 'push-reference-snapshot-v1',
  brandGuide: {
    guideRef: 'brand-guide',
    brandName: 'Бренд',
    locale: 'ru-RU',
    approvedBrandNames: ['Бренд'],
    forbiddenPhrases: [],
    voiceCodes: [],
  },
  terminology: [],
  promotions: [],
  products: [],
  offers: [],
  eligibility: [],
  campaignObjectives: [],
  deliverySlas: [],
});

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось выполнить операцию со снимком источников',
);

export const PushReferenceSnapshotsWorkspace: React.FC = () => {
  const { navigate, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(
    (state) => state.selectedProjectId,
  );
  const setStoredProjectId = useTestCasesStore(
    (state) => state.setSelectedProjectId,
  );
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(
    requestedProjectId || storedProjectId || '',
  );
  const activeProjectId = useRef(projectId);
  activeProjectId.current = projectId;
  const [selectedId, setSelectedId] = useState('');
  const [name, setName] = useState('');
  const [effectiveFrom, setEffectiveFrom] = useState(
    toLocalInput(new Date()),
  );
  const [effectiveTo, setEffectiveTo] = useState(
    toLocalInput(new Date(Date.now() + 365 * DAY_MS)),
  );
  const [payloadText, setPayloadText] = useState(
    JSON.stringify(initialPayload(), null, 2),
  );
  const [localError, setLocalError] = useState<string | null>(null);
  const snapshotColumns = useMemo<ColumnDef<PushReferenceSnapshotSummary>[]>(
    () => [
      {
        key: 'version',
        label: 'Версия',
        width: '100px',
        sortable: true,
        visible: true,
        order: 0,
        render: snapshot => `v${snapshot.version}`,
      },
      {
        key: 'name',
        label: 'Имя',
        width: 'minmax(220px, 1.2fr)',
        sortable: true,
        visible: true,
        order: 1,
        render: snapshot => (
          <PushButton
            className={`${styles.tableCellButton} ${styles.tableCellLine}`}
            type="button"
            appearance="transparent"
            title={snapshot.name}
            onClick={() => setSelectedId(snapshot.id)}
          >
            {snapshot.name}
          </PushButton>
        ),
      },
      {
        key: 'effectiveFrom',
        label: 'Действует с',
        width: '168px',
        sortable: true,
        visible: true,
        order: 2,
        render: snapshot => new Date(
          snapshot.effectiveFrom,
        ).toLocaleString('ru-RU'),
      },
      {
        key: 'effectiveTo',
        label: 'Действует до',
        width: '168px',
        sortable: true,
        visible: true,
        order: 3,
        render: snapshot => new Date(
          snapshot.effectiveTo,
        ).toLocaleString('ru-RU'),
      },
      {
        key: 'payloadHash',
        label: 'Отпечаток',
        width: 'minmax(180px, 0.9fr)',
        sortable: true,
        visible: false,
        order: 4,
        render: snapshot => (
          <code title={snapshot.payloadHash}>
            {snapshot.payloadHash.slice(0, 16)}…
          </code>
        ),
      },
    ],
    [setSelectedId],
  );

  const openSnapshot = useCallback((snapshot: PushReferenceSnapshotSummary) => {
    setSelectedId(snapshot.id);
  }, []);
  const getSnapshotActionItems = useCallback((
    snapshot: PushReferenceSnapshotSummary,
  ): ContextMenuItem[] => [{
    key: 'open',
    label: 'Просмотреть снимок',
    icon: <ExternalLink />,
    onClick: () => openSnapshot(snapshot),
  }], [openSnapshot]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const snapshots = useQuery({
    queryKey: pushQualityKeys.referenceSnapshots(projectId),
    queryFn: () => listPushReferenceSnapshots(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const selected = useQuery({
    queryKey: pushQualityKeys.referenceSnapshot(projectId, selectedId),
    queryFn: () => getPushReferenceSnapshot(projectId, selectedId),
    enabled: Boolean(projectId && selectedId),
    ...pushIdentityQuery,
  });
  const publish = useMutation({
    mutationFn: async () => {
      setLocalError(null);
      let payload: PushReferenceSnapshotPayload;
      try {
        payload = JSON.parse(payloadText) as PushReferenceSnapshotPayload;
      } catch {
        throw new Error('Данные должны быть валидным JSON');
      }
      if (payload.schemaVersion !== 'push-reference-snapshot-v1') {
        throw new Error(
          'Требуется schemaVersion push-reference-snapshot-v1',
        );
      }
      return publishPushReferenceSnapshot(projectId, {
        name: name.trim(),
        effectiveFrom: new Date(effectiveFrom).toISOString(),
        effectiveTo: new Date(effectiveTo).toISOString(),
        payload,
      });
    },
    onSuccess: (snapshot) => {
      if (snapshot.projectId === activeProjectId.current) {
        setSelectedId(snapshot.id);
      }
      queryClient.setQueryData(
        pushQualityKeys.referenceSnapshot(snapshot.projectId, snapshot.id),
        snapshot,
      );
      void invalidatePushQualityMutation(queryClient, {
        type: 'REFERENCE_PUBLISHED',
        projectId: snapshot.projectId,
        snapshotId: snapshot.id,
      });
    },
    onError: (error) => setLocalError(errorText(error)),
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      activeProjectId.current = next;
      setProjectId(next);
      setSelectedId('');
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replace(
        `/ai-agent-testing/push-quality/references?projectId=${
          encodeURIComponent(next)
        }`,
      );
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const changeProject = (next: string) => {
    activeProjectId.current = next;
    setProjectId(next);
    setSelectedId('');
    setStoredProjectId(next || null);
    navigate(`/ai-agent-testing/push-quality/references${
      next ? `?projectId=${encodeURIComponent(next)}` : ''
    }`);
  };

  const canPublish = Boolean(
    projectId
      && name.trim()
      && effectiveFrom
      && effectiveTo
      && !publish.isPending,
  );

  return (
    <PushQualitySectionShell
      activeSection="references"
      title="Источники истины"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-reference-snapshots>
        <div className={styles.content}>
        <div
          className={`${styles.body} ${styles.referenceBody}`}
          data-push-reference-content
        >
          <section className={`${styles.card} ${styles.referenceEditor}`}>
            <div className={styles.formGrid}>
              <label className={styles.field}>
                <span>Имя новой версии</span>
                <input
                  value={name}
                  maxLength={160}
                  onChange={(event) => setName(event.target.value)}
                  placeholder="Бренд и предложения, июль 2026"
                />
              </label>
              <label className={styles.field}>
                <span>Действует с</span>
                <input
                  type="datetime-local"
                  value={effectiveFrom}
                  onChange={(event) => setEffectiveFrom(event.target.value)}
                />
              </label>
              <label className={styles.field}>
                <span>Действует до</span>
                <input
                  type="datetime-local"
                  value={effectiveTo}
                  onChange={(event) => setEffectiveTo(event.target.value)}
                />
              </label>
              <label className={`${styles.field} ${styles.fullWidth}`}>
                <span>Версионируемые данные источников (JSON)</span>
                <textarea
                  value={payloadText}
                  rows={22}
                  spellCheck={false}
                  onChange={(event) => setPayloadText(event.target.value)}
                  aria-describedby="push-reference-json-help"
                />
                <small id="push-reference-json-help">
                  Поддерживаются сведения о бренде, терминологии, акциях,
                  товарах, предложениях, условиях участия, целях кампании
                  и сроках доставки. Сервер проверяет границы, связи и
                  периоды действия.
                </small>
              </label>
            </div>
            <div className={styles.actions}>
              <PushButton
                appearance="primary"
                disabled={!canPublish}
                onClick={() => publish.mutate()}
              >
                Опубликовать неизменяемый снимок
              </PushButton>
            </div>
            {localError && (
              <PushFeedbackBanner intent="error">
                <PushFeedbackBody>{localError}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}
          </section>

          <section className={`${styles.card} ${styles.referenceHistory}`}>
            <div className={styles.sectionHeading}>
              <div>
                <span className={styles.eyebrow}>История версий</span>
                <h2>Опубликованные снимки</h2>
              </div>
            </div>
            <PushAsyncState label="снимки источников" resource={snapshots}>
              {(data) => data.length === 0 ? (
                <p>Для проекта пока нет снимков источников.</p>
              ) : (
                <PushDataTable<PushReferenceSnapshotSummary>
                  tableId="push-quality-reference-snapshots-v2"
                  ariaLabel="Версии снимков источников"
                  data={data}
                  defaultColumns={snapshotColumns}
                  getItemId={snapshot => snapshot.id}
                  onRowClick={openSnapshot}
                  getAdditionalContextMenuItems={getSnapshotActionItems}
                  pagination={{
                    initialPageSize: 50,
                    pageSizeOptions: [50, 100, 200],
                  }}
                />
              )}
            </PushAsyncState>
          </section>

          {selectedId && (
            <section className={styles.card}>
              <div className={styles.sectionHeading}>
                <div>
                  <span className={styles.eyebrow}>Только чтение</span>
                  <h2>Содержимое выбранной версии</h2>
                </div>
              </div>
              <PushAsyncState
                label="выбранный снимок"
                resource={selected}
              >
                {(data) => (
                <>
                  <p>
                    <strong>v{data.version}</strong>
                    {' · '}
                    <code>{data.payloadHash}</code>
                  </p>
                  <pre className={styles.metricJsonPreview}>
                    {JSON.stringify(data.payload, null, 2)}
                  </pre>
                </>
                )}
              </PushAsyncState>
            </section>
          )}
        </div>
      </div>
      </div>
    </PushQualitySectionShell>
  );
};
