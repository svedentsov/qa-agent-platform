import {
  Button,
  Field,
  Input,
  MessageBar,
  MessageBarBody,
  Select,
  Textarea,
} from '@fluentui/react-components';
import { Add20Regular, ArrowLeft20Regular } from '@fluentui/react-icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import { SearchInput } from '../../components/SearchInput';
import type { ColumnDef } from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { listPushEvaluationProjects } from './api';
import { PushAsyncState } from './PushAsyncState';
import { PushDataTable } from './PushDataTable';
import {
  createPushDatasetItemMvp,
  createPushDatasetMvp,
  createPushDatasetRevision,
  launchPushDatasetTestRun,
  listPushDatasetRevisions,
  listPushDatasetTestRunItems,
  listPushDatasetTestRuns,
  listPushDatasetsMvp,
  retryPushDatasetTestRun,
  type PushDataset,
  type PushDatasetDecision,
  type PushDatasetEvaluatorVersionSelection,
  type PushDatasetItem,
  type PushDatasetPurpose,
  type PushDatasetTestRun,
  type PushDatasetVerdict,
} from './pushDatasetMvpStore';
import { getPushEvaluatorProfileV1Default } from './pushEvaluatorProfileV1Api';
import { getGlobalPushEvaluator } from './pushGlobalEvaluatorApi';
import {
  matchPushDatasetRoute,
  pushDatasetCatalogHref,
  pushDatasetHref,
  pushDatasetItemHref,
} from './pushDatasetRoute';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushDatasetsPage.module.css';

const PURPOSE_LABELS: Record<PushDatasetPurpose, string> = {
  REGRESSION: 'Регрессия',
  CALIBRATION: 'Калибровка',
  HELD_OUT: 'Контрольная выборка',
};

const VERDICT_LABELS: Record<PushDatasetVerdict, string> = {
  PASS: 'Пропустить',
  WARN: 'Предупредить',
  REVIEW: 'На проверку',
  BLOCK: 'Заблокировать',
};

const decisionLabel = (decision: PushDatasetDecision): string => (
  decision === 'ABSTAIN'
    ? 'Воздержаться (ABSTAIN)'
    : `${VERDICT_LABELS[decision]} (${decision})`
);

const scoreRangeLabel = (minimum: number | null, maximum: number | null): string => {
  if (minimum == null && maximum == null) return 'Не проверяется';
  if (minimum != null && maximum != null) {
    return minimum === maximum ? String(minimum) : `${minimum}–${maximum}`;
  }
  return minimum != null ? `Не ниже ${minimum}` : `Не выше ${maximum}`;
};

const LABEL_STATUS_LABELS: Record<PushDatasetItem['labelStatus'], string> = {
  UNLABELED: 'Без разметки',
  LABELED: 'Размечен',
  REVIEWED: 'Проверен',
  ADJUDICATED: 'Согласован',
};

const RUN_STATUS_LABELS: Record<PushDatasetTestRun['status'], string> = {
  PREPARING: 'Подготовка',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершён',
  PARTIAL: 'Частично',
  FAILED: 'Ошибка',
};

const PLATFORM_LABELS: Record<PushDatasetItem['platform'], string> = {
  ANDROID: 'Android',
  IOS: 'iOS',
};

const CAMPAIGN_LABELS: Record<PushDatasetItem['campaignType'], string> = {
  PROMO: 'Промо',
  REACTIVATION: 'Реактивация',
  SERVICE: 'Сервисный',
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const formatPercent = (value: number): string => new Intl.NumberFormat('ru-RU', {
  style: 'percent',
  maximumFractionDigits: 1,
}).format(value);

const labeledCount = (dataset: PushDataset): number => dataset.items.filter(
  item => item.labelStatus !== 'UNLABELED',
).length;

const matchesDataset = (dataset: PushDataset, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    dataset.name,
    dataset.description,
    PURPOSE_LABELS[dataset.purpose],
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const matchesItem = (item: PushDatasetItem, query: string): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [
    item.title,
    item.description,
    item.locale,
    ...item.tags,
  ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const EmptyState = ({
  title,
  description,
}: {
  title: string;
  description: string;
}) => (
  <div className={styles.emptyState} role="status">
    <h2>{title}</h2>
    <p>{description}</p>
  </div>
);

const DatasetMvpNotice = () => (
  <MessageBar intent="info" className={styles.mvpNotice}>
    <MessageBarBody>
      <strong>Серверный MVP.</strong> Датасеты и примеры хранятся в проекте.
      Контрольные ответы held-out наборов скрыты; import и export пока не входят в экран.
    </MessageBarBody>
  </MessageBar>
);

const DatasetCreatePanel = ({
  busy,
  error,
  onCancel,
  onCreate,
}: {
  busy: boolean;
  error: string;
  onCancel: () => void;
  onCreate: (input: {
    name: string;
    description: string;
    purpose: PushDatasetPurpose;
  }) => void;
}) => {
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [purpose, setPurpose] = useState<PushDatasetPurpose>('REGRESSION');

  return (
    <form
      className={styles.createPanel}
      onSubmit={(event) => {
        event.preventDefault();
        if (name.trim()) onCreate({ name, description, purpose });
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2>Новый датасет</h2>
          <p>Создайте контейнер для размеченных примеров push-сообщений.</p>
        </div>
      </div>
      {error && <div className={styles.inlineError} role="alert">{error}</div>}
      <div className={styles.formGrid}>
        <Field label="Название" required>
          <Input
            autoFocus
            value={name}
            onChange={(_, data) => setName(data.value)}
            placeholder="Например, Регрессия сервисных пушей"
          />
        </Field>
        <Field label="Назначение">
          <Select
            value={purpose}
            onChange={(_, data) => setPurpose(data.value as PushDatasetPurpose)}
          >
            {Object.entries(PURPOSE_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </Select>
        </Field>
        <Field className={styles.fullWidth} label="Описание">
          <Textarea
            resize="vertical"
            value={description}
            onChange={(_, data) => setDescription(data.value)}
            placeholder="Что проверяет набор и когда его использовать"
          />
        </Field>
      </div>
      <div className={styles.formActions}>
        <Button type="button" onClick={onCancel}>Отмена</Button>
        <Button
          appearance="primary"
          type="submit"
          disabled={busy || !name.trim()}
        >
          {busy ? 'Создаём…' : 'Создать датасет'}
        </Button>
      </div>
    </form>
  );
};

const ItemCreatePanel = ({
  busy,
  error,
  onCancel,
  onCreate,
}: {
  busy: boolean;
  error: string;
  onCancel: () => void;
  onCreate: (input: {
    title: string;
    description: string;
    locale: string;
    platform: PushDatasetItem['platform'];
    campaignType: PushDatasetItem['campaignType'];
    expectedVerdict: PushDatasetVerdict;
  }) => void;
}) => {
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [locale, setLocale] = useState('ru-RU');
  const [platform, setPlatform] = useState<PushDatasetItem['platform']>('ANDROID');
  const [campaignType, setCampaignType] = useState<PushDatasetItem['campaignType']>('PROMO');
  const [expectedVerdict, setExpectedVerdict] = useState<PushDatasetVerdict>('PASS');

  return (
    <form
      className={styles.createPanel}
      onSubmit={(event) => {
        event.preventDefault();
        if (title.trim() && description.trim()) {
          onCreate({
            title,
            description,
            locale,
            platform,
            campaignType,
            expectedVerdict,
          });
        }
      }}
    >
      <div className={styles.panelHeading}>
        <div>
          <h2>Новый пример</h2>
          <p>Добавьте push и ожидаемый итог проверки.</p>
        </div>
      </div>
      {error && <div className={styles.inlineError} role="alert">{error}</div>}
      <div className={styles.formGrid}>
        <Field label="Заголовок push" required>
          <Input
            autoFocus
            value={title}
            onChange={(_, data) => setTitle(data.value)}
          />
        </Field>
        <Field label="Ожидаемый вердикт">
          <Select
            value={expectedVerdict}
            onChange={(_, data) => setExpectedVerdict(data.value as PushDatasetVerdict)}
          >
            {Object.entries(VERDICT_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </Select>
        </Field>
        <Field className={styles.fullWidth} label="Текст push" required>
          <Textarea
            resize="vertical"
            value={description}
            onChange={(_, data) => setDescription(data.value)}
          />
        </Field>
        <Field label="Локаль">
          <Input value={locale} onChange={(_, data) => setLocale(data.value)} />
        </Field>
        <Field label="Платформа">
          <Select
            value={platform}
            onChange={(_, data) => setPlatform(data.value as PushDatasetItem['platform'])}
          >
            <option value="ANDROID">Android</option>
            <option value="IOS">iOS</option>
          </Select>
        </Field>
        <Field label="Тип кампании">
          <Select
            value={campaignType}
            onChange={(_, data) => setCampaignType(data.value as PushDatasetItem['campaignType'])}
          >
            {Object.entries(CAMPAIGN_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </Select>
        </Field>
      </div>
      <div className={styles.formActions}>
        <Button type="button" onClick={onCancel}>Отмена</Button>
        <Button
          appearance="primary"
          type="submit"
          disabled={busy || !title.trim() || !description.trim()}
        >
          {busy ? 'Добавляем…' : 'Добавить пример'}
        </Button>
      </div>
    </form>
  );
};

const Catalog = ({
  datasets,
  projectId,
  query,
  onQueryChange,
  onOpen,
}: {
  datasets: PushDataset[];
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onOpen: (dataset: PushDataset) => void;
}) => {
  const rows = useMemo(
    () => datasets.filter(dataset => matchesDataset(dataset, query)),
    [datasets, query],
  );
  const columns = useMemo<ColumnDef<PushDataset>[]>(() => [
    {
      key: 'name',
      label: 'Датасет',
      width: 'minmax(240px, 1.5fr)',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: dataset => dataset.name,
      render: dataset => (
        <button className={styles.cellLink} type="button" onClick={() => onOpen(dataset)}>
          <span>{dataset.name}</span>
          <small>{dataset.description || 'Без описания'}</small>
        </button>
      ),
    },
    {
      key: 'purpose',
      label: 'Назначение',
      width: '160px',
      sortable: true,
      visible: true,
      order: 1,
      sortValue: dataset => PURPOSE_LABELS[dataset.purpose],
      render: dataset => <span className={styles.pill}>{PURPOSE_LABELS[dataset.purpose]}</span>,
    },
    {
      key: 'items',
      label: 'Примеры',
      width: '96px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: dataset => dataset.items.length,
      render: dataset => dataset.items.length,
    },
    {
      key: 'labeled',
      label: 'Размечено',
      width: '112px',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: labeledCount,
      render: dataset => `${labeledCount(dataset)} / ${dataset.items.length}`,
    },
    {
      key: 'revision',
      label: 'Ревизия',
      width: '92px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: dataset => dataset.revision,
      render: dataset => `r${dataset.revision}`,
    },
    {
      key: 'updatedAt',
      label: 'Обновлён',
      width: '132px',
      sortable: true,
      visible: true,
      order: 5,
      sortValue: dataset => dataset.updatedAt,
      render: dataset => formatDate(dataset.updatedAt),
    },
  ], [onOpen]);

  return (
    <>
      <div className={styles.tableIntro}>
        <div>
          <h2>Датасеты проекта</h2>
          <p>Размеченные примеры для будущего измерения качества проверок.</p>
        </div>
        <SearchInput
          aria-label="Поиск датасетов"
          value={query}
          onChange={onQueryChange}
          placeholder="Найти датасет…"
          wrapperClassName={styles.search}
        />
      </div>
      {rows.length === 0 ? (
        <EmptyState
          title={query ? 'Ничего не найдено' : 'Пока нет датасетов'}
          description={query
            ? 'Измените запрос или очистите поиск.'
            : 'Создайте первый набор и добавьте в него примеры.'}
        />
      ) : (
        <>
          <div className={styles.desktopTable}>
            <PushDataTable
              ariaLabel="Датасеты проекта"
              tableId={`push-datasets-mvp-${projectId}`}
              data={rows}
              defaultColumns={columns}
              configurable={false}
              pagination={{ initialPageSize: 10 }}
              getItemId={dataset => dataset.id}
              onRowClick={onOpen}
            />
          </div>
          <div className={styles.mobileCards} aria-label="Датасеты проекта">
            {rows.map(dataset => (
              <button key={dataset.id} className={styles.mobileCard} type="button" onClick={() => onOpen(dataset)}>
                <span className={styles.mobileCardTop}>
                  <strong>{dataset.name}</strong>
                  <span className={styles.pill}>{PURPOSE_LABELS[dataset.purpose]}</span>
                </span>
                <span className={styles.cardDescription}>{dataset.description || 'Без описания'}</span>
                <span className={styles.cardMeta}>
                  {dataset.items.length} прим. · {labeledCount(dataset)} размеч. · r{dataset.revision}
                </span>
              </button>
            ))}
          </div>
        </>
      )}
    </>
  );
};

const DatasetRunsPanel = ({ dataset, projectId }: {
  dataset: PushDataset;
  projectId: string;
}) => {
  const queryClient = useQueryClient();
  const [selectionMode, setSelectionMode] = useState<'PROFILE' | 'EXACT'>('PROFILE');
  const [selectedVersions, setSelectedVersions] = useState<Record<string, string>>({});
  const [selectedRunId, setSelectedRunId] = useState('');

  const revisions = useQuery({
    queryKey: ['push-dataset-revisions', projectId, dataset.id],
    queryFn: () => listPushDatasetRevisions(projectId, dataset.id),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const runs = useQuery({
    queryKey: ['push-dataset-test-runs', projectId, dataset.id],
    queryFn: () => listPushDatasetTestRuns(projectId, dataset.id),
    enabled: Boolean(projectId),
    refetchInterval: 2_000,
    ...pushIdentityQuery,
  });
  const defaultProfile = useQuery({
    queryKey: ['push-dataset-default-profile', projectId],
    queryFn: () => getPushEvaluatorProfileV1Default(projectId),
    enabled: Boolean(projectId),
    retry: false,
    ...pushIdentityQuery,
  });
  const bindings = defaultProfile.data?.publication.publication.bindings ?? [];
  const histories = useQuery({
    queryKey: ['push-dataset-evaluator-histories', bindings.map(binding => binding.evaluatorCode)],
    queryFn: async () => Promise.all(bindings.map(async binding => ({
      evaluatorCode: binding.evaluatorCode,
      detail: (await getGlobalPushEvaluator(binding.evaluatorCode)).resource,
    }))),
    enabled: selectionMode === 'EXACT' && bindings.length > 0,
    staleTime: 30_000,
    ...pushIdentityQuery,
  });
  const runItems = useQuery({
    queryKey: ['push-dataset-test-run-items', projectId, selectedRunId],
    queryFn: () => listPushDatasetTestRunItems(projectId, selectedRunId),
    enabled: Boolean(selectedRunId),
    refetchInterval: selectedRunId ? 2_000 : false,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!bindings.length) return;
    setSelectedVersions(current => Object.fromEntries(bindings.map(binding => [
      binding.evaluatorCode,
      current[binding.evaluatorCode] ?? binding.evaluatorVersionId,
    ])));
  }, [bindings]);

  const launch = useMutation({
    mutationFn: async () => {
      const profile = defaultProfile.data?.publication;
      if (!profile) throw new Error('Сначала опубликуйте и выберите профиль проверок.');
      let revision = revisions.data?.find(item => item.datasetRevision === dataset.revision);
      if (!revision) {
        revision = await createPushDatasetRevision(projectId, dataset.id, dataset.revision);
      }
      const evaluatorVersions: PushDatasetEvaluatorVersionSelection[] = selectionMode === 'EXACT'
        ? bindings.map(binding => ({
          evaluatorCode: binding.evaluatorCode,
          evaluatorVersionId: selectedVersions[binding.evaluatorCode] ?? binding.evaluatorVersionId,
        }))
        : [];
      return launchPushDatasetTestRun(projectId, dataset.id, {
        datasetRevisionId: revision.id,
        profilePublicationId: profile.id,
        evaluatorVersions,
      });
    },
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['push-dataset-revisions', projectId, dataset.id] }),
        queryClient.invalidateQueries({ queryKey: ['push-dataset-test-runs', projectId, dataset.id] }),
      ]);
    },
  });
  const retryRun = useMutation({
    mutationFn: (runId: string) => retryPushDatasetTestRun(projectId, runId),
    onSuccess: async (run) => {
      setSelectedRunId(run.id);
      await queryClient.invalidateQueries({
        queryKey: ['push-dataset-test-runs', projectId, dataset.id],
      });
    },
  });

  const latestRevision = revisions.data?.[0];
  const profile = defaultProfile.data?.publication;
  const exactReady = selectionMode === 'PROFILE'
    || (histories.isSuccess && bindings.every(binding => selectedVersions[binding.evaluatorCode]));
  const canLaunch = labeledCount(dataset) > 0
    && Boolean(profile)
    && bindings.length > 0
    && exactReady
    && !launch.isPending;
  const selectedRun = runs.data?.find(run => run.id === selectedRunId);

  return (
    <section className={styles.runsPanel} aria-labelledby="dataset-runs-heading">
      <div className={styles.runsHeading}>
        <div>
          <h2 id="dataset-runs-heading">Тестовые прогоны</h2>
          <p>Зафиксируйте текущую разметку и проверьте её опубликованным набором проверок.</p>
        </div>
        <div className={styles.runActions}>
          <Select
            aria-label="Конфигурация проверок"
            value={selectionMode}
            onChange={(_, data) => setSelectionMode(data.value as 'PROFILE' | 'EXACT')}
          >
            <option value="PROFILE">Опубликованный профиль</option>
            <option value="EXACT">Конкретные версии</option>
          </Select>
          <Button
            appearance="primary"
            className={styles.primaryAction}
            disabled={!canLaunch}
            onClick={() => launch.mutate()}
          >
            {launch.isPending ? 'Запускаем…' : 'Запустить прогон'}
          </Button>
        </div>
      </div>

      {defaultProfile.isLoading || revisions.isLoading ? (
        <div className={styles.runMessage} role="status">Готовим параметры запуска…</div>
      ) : defaultProfile.isError ? (
        <div className={styles.runMessage} role="alert">
          Нет выбранного опубликованного профиля. Выберите профиль в разделе «Профили» и повторите.
          <Button size="small" onClick={() => void defaultProfile.refetch()}>Проверить снова</Button>
        </div>
      ) : labeledCount(dataset) === 0 ? (
        <div className={styles.runMessage} role="status">Для запуска нужен хотя бы один размеченный пример.</div>
      ) : (
        <div className={styles.runMeta}>
          <span>Профиль v{profile?.publication.profileVersion}</span>
          <span>{bindings.length} проверок</span>
          <span>{latestRevision?.datasetRevision === dataset.revision
            ? `Снимок r${latestRevision.revisionNumber} готов`
            : 'Снимок будет создан при запуске'}</span>
        </div>
      )}

      {selectionMode === 'EXACT' && (
        <div className={styles.versionGrid} aria-label="Версии проверок">
          {histories.isLoading ? (
            <div className={styles.runMessage} role="status">Загружаем версии проверок…</div>
          ) : histories.isError ? (
            <div className={styles.runMessage} role="alert">
              Не удалось загрузить версии. <Button size="small" onClick={() => void histories.refetch()}>Повторить</Button>
            </div>
          ) : histories.data?.map(({ evaluatorCode, detail }) => (
            <Field key={evaluatorCode} label={detail.definition.label || evaluatorCode}>
              <Select
                value={selectedVersions[evaluatorCode] ?? ''}
                onChange={(_, data) => setSelectedVersions(current => ({
                  ...current,
                  [evaluatorCode]: data.value,
                }))}
              >
                {detail.versions.map(version => (
                  <option key={version.versionId} value={version.versionId}>
                    v{version.version}{version.production ? ' · production' : ''}{version.current ? ' · latest' : ''}
                  </option>
                ))}
              </Select>
            </Field>
          ))}
        </div>
      )}

      {(launch.error || retryRun.error) && (
        <div className={styles.inlineError} role="alert">
          {(launch.error ?? retryRun.error) instanceof Error
            ? (launch.error ?? retryRun.error as Error).message
            : 'Не удалось выполнить операцию с прогоном.'}
        </div>
      )}

      {runs.isError ? (
        <div className={styles.runMessage} role="alert">
          Не удалось загрузить прогоны. <Button size="small" onClick={() => void runs.refetch()}>Повторить</Button>
        </div>
      ) : runs.data?.length ? (
        <div className={styles.runLayout}>
          <div className={styles.runList} aria-label="История тестовых прогонов">
            {runs.data.slice(0, 8).map(run => (
              <button
                key={run.id}
                type="button"
                className={`${styles.runRow} ${selectedRunId === run.id ? styles.runRowSelected : ''}`}
                onClick={() => setSelectedRunId(run.id)}
              >
                <span className={`${styles.runStatus} ${styles[`run${run.status}`]}`}>
                  {RUN_STATUS_LABELS[run.status]}
                </span>
                <strong>{formatDateTime(run.createdAt)}</strong>
                <span>{run.completedItemCount} / {run.itemCount} прим.</span>
                <span>попытка {run.attempt}</span>
              </button>
            ))}
          </div>
          {selectedRun ? (
            <div className={styles.runDetail} aria-live="polite">
              <div className={styles.runDetailHeading}>
                <div>
                  <h3>Результат прогона</h3>
                  <p>{RUN_STATUS_LABELS[selectedRun.status]} · профиль v{selectedRun.profileVersion}</p>
                </div>
                {(selectedRun.status === 'FAILED' || selectedRun.status === 'PARTIAL') && (
                  <Button
                    size="small"
                    disabled={retryRun.isPending}
                    onClick={() => retryRun.mutate(selectedRun.id)}
                  >
                    {retryRun.isPending ? 'Повторяем…' : 'Повторить'}
                  </Button>
                )}
              </div>
              {selectedRun.failureCode && <p className={styles.failureCode}>{selectedRun.failureCode}</p>}
              {selectedRun.metrics && Object.entries(selectedRun.metrics.evaluators).length > 0 ? (
                <div className={styles.metricTable}>
                  <div className={styles.metricHeader}><span>Проверка</span><span>Accuracy</span><span>F1</span><span>Abstain</span></div>
                  {Object.entries(selectedRun.metrics.evaluators).map(([code, metric]) => (
                    <div key={code} className={styles.metricRow}>
                      <strong title={code}>{code}</strong>
                      <span>{formatPercent(metric.accuracy)}</span>
                      <span>{formatPercent(metric.f1)}</span>
                      <span>{metric.abstained}</span>
                    </div>
                  ))}
                </div>
              ) : (
                <p className={styles.runEmptyDetail}>Метрики появятся после завершения обработки.</p>
              )}
              {runItems.isLoading ? (
                <p className={styles.runEmptyDetail}>Загружаем примеры…</p>
              ) : runItems.data?.length ? (
                <ul className={styles.runItemList}>
                  {runItems.data.slice(0, 5).map((item) => {
                    const itemMetrics = Object.values(item.quality ?? {});
                    const metricLabel = item.detailsRedacted
                      ? 'Детали скрыты'
                      : itemMetrics.length
                        ? `${formatPercent(itemMetrics[0].exactDecisionAccuracy)} совпадений`
                        : item.status === 'COMPLETED'
                          ? 'Готово'
                          : item.status === 'FAILED' ? 'Ошибка' : 'В очереди';
                    return (
                      <li key={item.itemId}>
                        <span>{item.name}</span>
                        <strong>{metricLabel}</strong>
                      </li>
                    );
                  })}
                </ul>
              ) : null}
            </div>
          ) : (
            <div className={styles.runEmptyDetail}>Выберите прогон, чтобы увидеть метрики и состояние примеров.</div>
          )}
        </div>
      ) : (
        <div className={styles.runEmptyDetail}>Прогонов пока нет. Первый запуск создаст неизменяемый снимок текущей разметки.</div>
      )}
    </section>
  );
};

const DatasetWorkspace = ({
  dataset,
  projectId,
  query,
  onQueryChange,
  onOpenItem,
}: {
  dataset: PushDataset;
  projectId: string;
  query: string;
  onQueryChange: (value: string) => void;
  onOpenItem: (item: PushDatasetItem) => void;
}) => {
  const rows = useMemo(
    () => dataset.items.filter(item => matchesItem(item, query)),
    [dataset.items, query],
  );
  const columns = useMemo<ColumnDef<PushDatasetItem>[]>(() => [
    {
      key: 'push',
      label: 'Push-сообщение',
      width: 'minmax(260px, 1.7fr)',
      sortable: true,
      visible: true,
      order: 0,
      sortValue: item => item.title,
      render: item => (
        <button className={styles.cellLink} type="button" onClick={() => onOpenItem(item)}>
          <span>{item.title}</span>
          <small>{item.description}</small>
        </button>
      ),
    },
    {
      key: 'verdict',
      label: 'Ожидается',
      width: '132px',
      sortable: true,
      visible: true,
      order: 1,
      sortValue: item => item.oracleVisible ? item.expectedVerdict : '',
      render: item => item.oracleVisible
        ? <span className={`${styles.pill} ${styles[`verdict${item.expectedVerdict}`]}`}>{VERDICT_LABELS[item.expectedVerdict]}</span>
        : <span>Скрыто</span>,
    },
    {
      key: 'context',
      label: 'Контекст',
      width: '164px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: item => `${item.locale}-${item.platform}`,
      render: item => `${item.locale} · ${PLATFORM_LABELS[item.platform]}`,
    },
    {
      key: 'labelStatus',
      label: 'Разметка',
      width: '112px',
      sortable: true,
      visible: true,
      order: 3,
      sortValue: item => item.labelStatus,
      render: item => LABEL_STATUS_LABELS[item.labelStatus],
    },
    {
      key: 'updatedAt',
      label: 'Обновлён',
      width: '132px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: item => item.updatedAt,
      render: item => formatDate(item.updatedAt),
    },
  ], [onOpenItem]);

  return (
    <div className={styles.datasetWorkspace}>
      <div className={styles.datasetOverview}>
        <section className={styles.summary} aria-label="Сводка датасета">
          <div><span>Назначение</span><strong>{PURPOSE_LABELS[dataset.purpose]}</strong></div>
          <div><span>Ревизия</span><strong>r{dataset.revision}</strong></div>
          <div><span>Примеры</span><strong>{dataset.items.length}</strong></div>
          <div><span>Размечено</span><strong>{labeledCount(dataset)}</strong></div>
        </section>
        <DatasetRunsPanel dataset={dataset} projectId={projectId} />
      </div>
      <section className={styles.examplesSection} aria-labelledby="dataset-examples-heading">
        <div className={styles.tableIntro}>
          <div>
            <h2 id="dataset-examples-heading">Примеры</h2>
            <p>{dataset.description || 'Размеченные push-сообщения этого набора.'}</p>
          </div>
          <SearchInput
            aria-label="Поиск примеров"
            value={query}
            onChange={onQueryChange}
            placeholder="Текст, локаль или тег…"
            wrapperClassName={styles.search}
          />
        </div>
        {rows.length === 0 ? (
          <EmptyState
            title={query ? 'Ничего не найдено' : 'В датасете пока нет примеров'}
            description={query
              ? 'Измените запрос или очистите поиск.'
              : 'Добавьте первый push и его ожидаемый вердикт.'}
          />
        ) : (
          <>
            <div className={styles.desktopTable}>
              <PushDataTable
                ariaLabel="Примеры датасета"
                tableId={`push-dataset-items-mvp-${projectId}-${dataset.id}`}
                data={rows}
                defaultColumns={columns}
                configurable={false}
                pagination={{ initialPageSize: 10 }}
                getItemId={item => item.id}
                onRowClick={onOpenItem}
              />
            </div>
            <div className={styles.mobileCards} aria-label="Примеры датасета">
              {rows.map(item => (
                <button key={item.id} className={styles.mobileCard} type="button" onClick={() => onOpenItem(item)}>
                  <span className={styles.mobileCardTop}>
                    <strong>{item.title}</strong>
                    {item.oracleVisible
                      ? <span className={`${styles.pill} ${styles[`verdict${item.expectedVerdict}`]}`}>{VERDICT_LABELS[item.expectedVerdict]}</span>
                      : <span>Скрыто</span>}
                  </span>
                  <span className={styles.cardDescription}>{item.description}</span>
                  <span className={styles.cardMeta}>{item.locale} · {PLATFORM_LABELS[item.platform]} · {LABEL_STATUS_LABELS[item.labelStatus]}</span>
                </button>
              ))}
            </div>
          </>
        )}
      </section>
    </div>
  );
};

const ExpectedOutput = ({ item }: { item: PushDatasetItem }) => {
  if (!item.oracleVisible) {
    return (
      <div className={styles.expectationNotice}>
        <strong>Oracle скрыт для контрольной выборки</strong>
        <p>Эталон хранится на сервере и станет доступен только в результате сравнения.</p>
      </div>
    );
  }

  if (item.evaluatorExpectations.length === 0) {
    return (
      <>
        <div className={styles.expectedOutput}>
          <h3>Ожидаемый output evaluator</h3>
          <dl className={styles.outputGrid}>
            <div><dt><code>decision</code></dt><dd>{decisionLabel(item.expectedVerdict)}</dd></div>
            <div><dt><code>score</code></dt><dd>Не проверяется</dd></div>
            <div><dt><code>findingCodes</code></dt><dd>Не проверяются</dd></div>
          </dl>
        </div>
        <div className={styles.expectationNotice}>
          <strong>Нет ожидания для конкретной проверки</strong>
          <p>Название датасета не выбирает evaluator автоматически. Нужную версию выбирают при запуске; без отдельного oracle сервер сравнит общий decision, но не score и findingCodes.</p>
        </div>
      </>
    );
  }

  return (
    <div className={styles.expectedOutput}>
      <h3>Ожидания по проверкам</h3>
      <div className={styles.expectationList}>
        {item.evaluatorExpectations.map(expectation => (
          <section key={expectation.code} className={styles.expectationItem} aria-label={expectation.code}>
            <strong><code>{expectation.code}</code></strong>
            <dl className={styles.outputGrid}>
              <div><dt><code>decision</code></dt><dd>{decisionLabel(expectation.decision)}</dd></div>
              <div><dt><code>score</code></dt><dd>{scoreRangeLabel(expectation.minimumScore, expectation.maximumScore)}</dd></div>
              <div>
                <dt><code>findingCodes</code></dt>
                <dd>{expectation.findingCodes.length ? expectation.findingCodes.join(', ') : 'Не проверяются'}</dd>
              </div>
            </dl>
          </section>
        ))}
      </div>
    </div>
  );
};

const ItemDetail = ({ dataset, item }: {
  dataset: PushDataset;
  item: PushDatasetItem;
}) => (
  <div className={styles.detailGrid}>
    <section className={styles.detailSection} aria-labelledby="dataset-item-input-heading">
      <div className={styles.detailHeading}>
        <div>
          <h2 id="dataset-item-input-heading">Что отправится в проверку</h2>
          <p>Фактический payload тестового прогона.</p>
        </div>
      </div>
      <div className={styles.payloadFields}>
        <div className={styles.payloadField}>
          <code>title</code>
          <p>{item.title}</p>
        </div>
        <div className={styles.payloadField}>
          <code>description</code>
          <p>{item.description}</p>
        </div>
        <div className={`${styles.payloadField} ${styles.payloadMeta}`}>
          <code>user_id</code>
          <p>
            {item.id}
            <span>Технический идентификатор для связи результата с примером.</span>
          </p>
        </div>
      </div>
      <div className={styles.contextBlock}>
        <h3>Контекст датасета</h3>
        <p>Эти поля хранятся с примером, но в текущий payload evaluator не входят.</p>
        <dl className={styles.definitionGrid}>
          <div><dt>Локаль</dt><dd>{item.locale}</dd></div>
          <div><dt>Платформа</dt><dd>{PLATFORM_LABELS[item.platform]}</dd></div>
          <div><dt>Кампания</dt><dd>{CAMPAIGN_LABELS[item.campaignType]}</dd></div>
          <div><dt>Датасет</dt><dd>{dataset.name}</dd></div>
        </dl>
      </div>
    </section>
    <section className={styles.detailSection} aria-labelledby="dataset-item-oracle-heading">
      <div className={styles.oracleHeadline}>
        <div>
          <h2 id="dataset-item-oracle-heading">Что считается правильным</h2>
          <p>Серверный oracle для расчёта качества.</p>
        </div>
        {item.oracleVisible
          ? <span className={`${styles.pill} ${styles[`verdict${item.expectedVerdict}`]}`}>{VERDICT_LABELS[item.expectedVerdict]}</span>
          : <span>Скрыто</span>}
      </div>
      <div className={styles.oracleBoundary} role="note">
        <strong>Не отправляется в LLM</strong>
        <span>Сервер сравнит oracle с ответом только после выполнения проверки.</span>
      </div>
      <ExpectedOutput item={item} />
      <dl className={styles.detailMeta}>
        <div><dt>Статус разметки</dt><dd>{LABEL_STATUS_LABELS[item.labelStatus]}</dd></div>
        <div><dt>Обновлён</dt><dd>{formatDate(item.updatedAt)}</dd></div>
      </dl>
      {item.tags.length > 0 && (
        <div className={styles.tags} aria-label="Теги">
          {item.tags.map(tag => <span key={tag}>#{tag}</span>)}
        </div>
      )}
    </section>
  </div>
);

export const PushDatasetsPage: React.FC = () => {
  const { navigate, pathname, replace, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [query, setQuery] = useState('');
  const [showCreate, setShowCreate] = useState(false);
  const route = useMemo(() => matchPushDatasetRoute(pathname), [pathname]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const datasets = useQuery({
    queryKey: pushQualityKeys.datasets(projectId),
    queryFn: () => listPushDatasetsMvp(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      const suffix = pathname.slice('/ai-agent-testing/push-quality/datasets'.length);
      replace(`${pushDatasetCatalogHref(next).split('?')[0]}${suffix}?projectId=${encodeURIComponent(next)}`);
    }
  }, [
    pathname,
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    setQuery('');
    setShowCreate(false);
  }, [pathname]);

  const currentDataset = route?.kind === 'dataset' || route?.kind === 'item'
    ? datasets.data?.find(dataset => dataset.id === route.datasetId) ?? null
    : null;
  const currentItem = route?.kind === 'item'
    ? currentDataset?.items.find(item => item.id === route.itemId) ?? null
    : null;

  const createDataset = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetMvp>[1]) => (
      createPushDatasetMvp(projectId, input)
    ),
    onSuccess: async (created) => {
      await queryClient.invalidateQueries({ queryKey: pushQualityKeys.datasets(projectId) });
      setShowCreate(false);
      navigate(pushDatasetHref(projectId, created.id));
    },
  });
  const createItem = useMutation({
    mutationFn: (input: Parameters<typeof createPushDatasetItemMvp>[2]) => {
      if (!currentDataset) throw new Error('Датасет не найден');
      return createPushDatasetItemMvp(projectId, currentDataset.id, input);
    },
    onSuccess: async (created) => {
      await queryClient.invalidateQueries({ queryKey: pushQualityKeys.datasets(projectId) });
      setShowCreate(false);
      navigate(pushDatasetItemHref(projectId, created.datasetId, created.id));
    },
  });

  const changeProject = (next: string) => {
    setProjectId(next);
    setStoredProjectId(next || null);
    navigate(pushDatasetCatalogHref(next));
  };

  const pageTitle = route?.kind === 'item'
    ? currentItem?.title ?? 'Пример датасета'
    : route?.kind === 'dataset'
      ? currentDataset?.name ?? 'Датасет'
      : 'Датасеты';
  const createError = createDataset.error instanceof Error
    ? createDataset.error.message
    : createItem.error instanceof Error
      ? createItem.error.message
      : '';
  const invalidRoute = route === null;
  const missingEntity = Boolean(
    datasets.data
    && ((route?.kind === 'dataset' && !currentDataset)
      || (route?.kind === 'item' && (!currentDataset || !currentItem))),
  );

  const actions = route?.kind === 'catalog' ? (
    <Button
      appearance="primary"
      className={styles.primaryAction}
      icon={<Add20Regular />}
      disabled={!projectId}
      onClick={() => {
        createDataset.reset();
        setShowCreate(value => !value);
      }}
    >
      Новый датасет
    </Button>
  ) : route?.kind === 'dataset' && currentDataset ? (
    <Button
      appearance="primary"
      className={styles.primaryAction}
      icon={<Add20Regular />}
      onClick={() => {
        createItem.reset();
        setShowCreate(value => !value);
      }}
    >
      Добавить пример
    </Button>
  ) : undefined;

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      projectId={projectId}
      onProjectChange={changeProject}
      title={pageTitle}
      actions={actions}
      navigationActions={route?.kind === 'item' && currentDataset ? (
        <Button
          appearance="subtle"
          icon={<ArrowLeft20Regular />}
          onClick={() => navigate(pushDatasetHref(projectId, currentDataset.id))}
        >
          К примерам
        </Button>
      ) : undefined}
      breadcrumbFileName={route?.kind === 'item' ? currentDataset?.name : undefined}
      breadcrumbFileHref={route?.kind === 'item' && currentDataset
        ? pushDatasetHref(projectId, currentDataset.id)
        : undefined}
    >
      <main className={styles.workspace}>
        <DatasetMvpNotice />
        {showCreate && route?.kind === 'catalog' && (
          <DatasetCreatePanel
            busy={createDataset.isPending}
            error={createError}
            onCancel={() => setShowCreate(false)}
            onCreate={input => createDataset.mutate(input)}
          />
        )}
        {showCreate && route?.kind === 'dataset' && currentDataset && (
          <ItemCreatePanel
            busy={createItem.isPending}
            error={createError}
            onCancel={() => setShowCreate(false)}
            onCreate={input => createItem.mutate(input)}
          />
        )}
        {projects.isLoading ? (
          <div className={styles.asyncState} role="status">Загружаем проекты…</div>
        ) : projects.isError ? (
          <div className={styles.asyncState} role="alert">
            Не удалось загрузить проекты. <Button size="small" onClick={() => void projects.refetch()}>Повторить</Button>
          </div>
        ) : !projectId ? (
          <EmptyState title="Выберите проект" description="Датасеты создаются отдельно для каждого проекта." />
        ) : invalidRoute ? (
          <EmptyState title="Некорректная ссылка" description="Откройте каталог датасетов и выберите нужный набор." />
        ) : (
          <PushAsyncState resource={datasets} label="датасеты проекта" className={styles.resourceState}>
            {(loaded) => missingEntity ? (
              <EmptyState title="Объект не найден" description="Возможно, он был удалён или ссылка устарела." />
            ) : route.kind === 'catalog' ? (
              <Catalog
                datasets={loaded}
                projectId={projectId}
                query={query}
                onQueryChange={setQuery}
                onOpen={dataset => navigate(pushDatasetHref(projectId, dataset.id))}
              />
            ) : route.kind === 'dataset' && currentDataset ? (
              <DatasetWorkspace
                dataset={currentDataset}
                projectId={projectId}
                query={query}
                onQueryChange={setQuery}
                onOpenItem={item => navigate(pushDatasetItemHref(projectId, currentDataset.id, item.id))}
              />
            ) : route.kind === 'item' && currentDataset && currentItem ? (
              <ItemDetail dataset={currentDataset} item={currentItem} />
            ) : null}
          </PushAsyncState>
        )}
      </main>
    </PushQualitySectionShell>
  );
};

export default PushDatasetsPage;
