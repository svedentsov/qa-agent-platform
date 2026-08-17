import {
  Field,
  Input,
  MessageBar,
  MessageBarBody,
  MessageBarTitle,
  Radio,
  Select,
  Spinner,
  Text,
  Textarea,
} from '@fluentui/react-components';
import {
  Add20Regular,
  ArrowLeft20Regular,
  History20Regular,
  LockClosed20Regular,
  Save20Regular,
  Warning20Regular,
} from '@fluentui/react-icons';
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { ApiError } from '../../api';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { SectionHeader } from '../../components/containers';
import { Button } from '../../components/elements';
import {
  AppPageState,
  AppStatusBadge,
  type AppStatusTone,
} from '../../components/fluent';
import {
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  DEFAULT_TABLE_PAGE_SIZE,
  DateCell,
  TABLE_PAGE_SIZE_OPTIONS,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  FilterButton,
  FilterDropdown,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  abandonPushProfileDraft,
  createPushProfileDraft,
  createPushProfileVersionDraft,
  createPushProfileIdempotencyKey,
  getPushProfileDraft,
  listPushProjectDictionaryVersions,
  makeDefaultPushProfileVersion,
  publishPushProfileDraft,
  previewPushProfileScoreFormula,
  retirePushProfileVersion,
  updatePushProfileDraft,
  validatePushProfileDraft,
  type PushProfileCapabilities,
  type PushProfileCatalog,
  type PushProfileDraft,
  type PushProfileEnvelope,
  type PushProfileForm,
  type PushScoreFormulaDefinition,
  type PushProfileFamily,
  type PushProfileVersion,
  type PushProfileVersionDetail,
  type PushProjectDictionaryType,
} from './pushProfileApi';
import {
  getPushEvaluator,
  listPushEvaluators,
  type PushEvaluatorSummaryV1,
} from './pushEvaluatorApi';
import {
  PUSH_PROFILE_ROOT,
  pushProfileErrorMessage,
  pushProfileFormErrors,
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PushDataTable } from './PushDataTable';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
  usePushProfileDraftResources,
  usePushProfileFamilies,
  usePushProfileFoundation,
  usePushProfileVersionResources,
} from './usePushProfileResources';
import styles from './PushProfileWorkspace.module.css';

type ProfileCapabilityCode = PushProfileCapabilities['operations'][number]['code'];

const PUSH_PROFILE_DRAFT_ACTIONS_ID = 'push-profile-draft-navigation-actions';

const PUSH_PROFILE_DRAFT_SECTIONS = [
  { id: 'identity', label: 'Название и применение', panelId: 'profile-draft-section-identity' },
  { id: 'evaluators', label: 'Проверки', panelId: 'profile-draft-section-evaluators' },
  { id: 'formula', label: 'Формула оценки', panelId: 'profile-draft-section-formula' },
  { id: 'publication', label: 'Публикация', panelId: 'profile-draft-section-publication' },
] as const;

type PushProfileDraftSection = (typeof PUSH_PROFILE_DRAFT_SECTIONS)[number]['id'];

const profileDraftSectionFromHash = (hash: string): PushProfileDraftSection => {
  const panelId = hash.replace(/^#/, '');
  return PUSH_PROFILE_DRAFT_SECTIONS.find((item) => item.panelId === panelId)?.id
    ?? 'identity';
};

const capabilityAllowed = (
  capabilities: PushProfileCapabilities,
  code: ProfileCapabilityCode,
): boolean => capabilities.operations.some(
  (operation) => operation.code === code && operation.allowed,
);

const mutationError = (error: unknown): { message: string; conflict: boolean } => ({
  message: pushProfileErrorMessage(error),
  conflict: error instanceof ApiError && (error.status === 409 || error.status === 412),
});

const formatDate = (value: string): string => new Date(value).toLocaleString(
  'ru-RU',
  { dateStyle: 'medium', timeStyle: 'short' },
);

const statusLabel = (status: string): string => ({
  DRAFT: 'Черновик',
  PUBLISHED: 'Опубликован',
  RETIRED: 'Выведен из использования',
  ABANDONED: 'Отменён',
  DIRTY: 'Есть непроверенные изменения',
  VALID: 'Готов к публикации',
  INVALID: 'Нужно исправить',
}[status] ?? status);

const statusTone = (status: string): AppStatusTone => ({
  DRAFT: 'warning',
  PUBLISHED: 'success',
  RETIRED: 'neutral',
  ABANDONED: 'neutral',
  DIRTY: 'warning',
  VALID: 'success',
  INVALID: 'danger',
}[status] as AppStatusTone | undefined) ?? 'neutral';

const ProfileLoading = ({ label = 'Загружаем конструктор профилей…' }) => (
  <AppPageState kind="loading" title={label} />
);

const ProfileError = ({ error, onRetry }: { error: unknown; onRetry?: () => void }) => (
  <AppPageState
    kind="error"
    title="Не удалось загрузить данные профилей"
    description={pushProfileErrorMessage(error)}
    actionLabel={onRetry ? 'Повторить' : undefined}
    onAction={onRetry}
  />
);

const PushProfileCatalogView = ({
  projectId,
  catalog,
  canEdit,
}: {
  projectId: string;
  catalog: PushProfileCatalog;
  canEdit: boolean;
}) => {
  const { navigate } = useRouter();
  const families = usePushProfileFamilies(projectId);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [catalogSort, setCatalogSort] = useState<SortState>({
    field: '',
    desc: false,
  });

  if (families.isLoading && !families.data) {
    return <ProfileLoading label="Загружаем профили проверок…" />;
  }
  if (families.isError && !families.data) {
    return <ProfileError error={families.error} onRetry={() => { void families.refetch(); }} />;
  }

  const items = families.data ?? [];
  const visibleItems = items.filter((family) => {
    const query = search.trim().toLocaleLowerCase('ru-RU');
    const matchesSearch = !query
      || family.name.toLocaleLowerCase('ru-RU').includes(query);
    const matchesStatus = statusFilter === 'ALL' || family.status === statusFilter;
    return matchesSearch && matchesStatus;
  });
  const openFamily = (family: PushProfileFamily) => {
    if (family.draftId) {
      navigate(pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(family.draftId)}`,
        projectId,
      ));
      return;
    }
    if (family.latestVersion) {
      navigate(pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
          + `/versions/${family.latestVersion}`,
        projectId,
      ));
    }
  };
  const columns: ColumnDef<PushProfileFamily>[] = [
    {
      key: 'checkbox',
      label: '',
      width: CHECKBOX_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 0,
    },
    {
      key: 'name',
      label: 'Профиль',
      width: 'minmax(240px, 1fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: (family) => (
        <button
          type="button"
          className={styles.profileNameLink}
          title={family.name}
          onClick={(event) => {
            event.stopPropagation();
            openFamily(family);
          }}
        >
          {family.name}
        </button>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      width: '224px',
      sortable: true,
      visible: true,
      order: 2,
      stretch: false,
      render: (family) => (
        <div className={styles.badgeGroup}>
          <AppStatusBadge tone={statusTone(family.status)}>
            {statusLabel(family.status)}
          </AppStatusBadge>
          {family.defaultProfile && (
            <AppStatusBadge tone="brand">По умолчанию</AppStatusBadge>
          )}
          <Text size={100}>{family.latestVersion ? `v${family.latestVersion}` : 'Без версии'}</Text>
        </div>
      ),
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 3,
      cellTooltip: false,
      stretch: false,
      render: (family) => <DateCell date={family.updatedAt} includeTime />,
    },
    {
      key: 'actions',
      label: 'Действия',
      width: '48px',
      sortable: false,
      visible: true,
      order: 4,
      align: 'center',
      renderHeader: () => <span className={styles.visuallyHidden}>Действия</span>,
    },
  ];

  return (
    <div
      className={`${styles.catalog} data-table-list-shell`}
      data-push-profile-v1-catalog="true"
    >
      <h2 className={styles.visuallyHidden}>Профили проверок</h2>

      {families.isError && families.data && (
        <MessageBar intent="warning">
          <MessageBarBody>
            Показаны ранее загруженные профили. Обновление временно недоступно.
          </MessageBarBody>
        </MessageBar>
      )}

      <PushDataTable
        ariaLabel="Профили проверок"
        tableId="push-profile-v1-catalog"
        className={styles.profileTable}
        data={visibleItems}
        defaultColumns={columns}
        configurable
        paginationClassName={styles.catalogPagination}
        pagination={{
          initialPageSize: DEFAULT_TABLE_PAGE_SIZE,
          pageSizeOptions: TABLE_PAGE_SIZE_OPTIONS,
        }}
        getItemId={(family) => family.profileFamilyId}
        sortState={catalogSort}
        onSort={(field) => setCatalogSort((current) => ({
          field,
          desc: current.field === field ? !current.desc : false,
        }))}
        onRowClick={(family) => openFamily(family)}
        emptyMessage="Профилей пока нет. Создайте черновик, затем зафиксируйте нужные проверки и их точные версии."
        renderActions={(family) => (
          <div className={styles.rowActions}>
            {family.draftId && canEdit && (
              <Button
                size="small"
                appearance="subtle"
                icon={<Save20Regular />}
                aria-label="Продолжить черновик"
                title="Продолжить черновик"
                onClick={() => navigate(pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(family.draftId!)}`,
                  projectId,
                ))}
              />
            )}
            {family.latestVersion && (!family.draftId || !canEdit) && (
              <Button
                size="small"
                appearance="subtle"
                icon={<History20Regular />}
                aria-label="История и настройки"
                title="История и настройки"
                onClick={() => navigate(pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
                    + `/versions/${family.latestVersion}`,
                  projectId,
                ))}
              />
            )}
            {family.latestVersion && family.draftId && canEdit && (
              <Button
                size="small"
                appearance="subtle"
                icon={<History20Regular />}
                aria-label={`История и настройки профиля ${family.name}`}
                title="История и настройки"
                onClick={() => navigate(pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
                    + `/versions/${family.latestVersion}`,
                  projectId,
                ))}
              />
            )}
          </div>
        )}
        toolbar={{
          className: styles.catalogToolbar,
          left: (
            <>
              <SearchInput
                aria-label="Поиск профилей проверок"
                value={search}
                onChange={(event) => setSearch(event.target.value)}
                placeholder="Поиск профилей..."
              />
              <FilterButton
                tooltip={statusFilter === 'ALL' ? 'Фильтры' : 'Фильтры: 1'}
                active={statusFilter !== 'ALL'}
                count={statusFilter === 'ALL' ? 0 : 1}
                onClearFilters={() => setStatusFilter('ALL')}
                dropdown={(
                  <FilterDropdown
                    configs={[{
                      key: 'status',
                      label: 'Статус',
                      options: [
                        { value: 'PUBLISHED', label: 'Опубликован' },
                        { value: 'DRAFT', label: 'Черновик' },
                        { value: 'RETIRED', label: 'Выведен из использования' },
                      ],
                    }]}
                    values={{ status: statusFilter === 'ALL' ? null : statusFilter }}
                    onChange={(_, value) => setStatusFilter(value ?? 'ALL')}
                    onClear={() => setStatusFilter('ALL')}
                  />
                )}
              />
            </>
          ),
          right: (
            <>
              <TableToolbarButton
                icon={<History20Regular />}
                iconOnly={false}
                tooltip="Показать профили прежних версий"
                onClick={() => navigate(pushProfileWithProject(
                  '/ai-agent-testing/push-quality/profiles',
                  projectId,
                ))}
              >
                Прежние версии
              </TableToolbarButton>
            </>
          ),
        }}
      />

    </div>
  );
};

const PushProfileCreateView = ({
  projectId,
  canEdit,
}: {
  projectId: string;
  canEdit: boolean;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const create = async () => {
    setBusy(true);
    setError(null);
    try {
      const envelope = await createPushProfileDraft(
        projectId,
        'RECOMMENDED',
        createPushProfileIdempotencyKey('create'),
      );
      queryClient.setQueryData(
        pushProfileKeys.draft(projectId, envelope.resource.id),
        envelope,
      );
      await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
      navigate(pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
        projectId,
      ));
    } catch (caught) {
      setError(pushProfileErrorMessage(caught));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className={styles.createView}>
      <Button
        appearance="subtle"
        icon={<ArrowLeft20Regular />}
        onClick={() => navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId))}
      >
        К профилям
      </Button>
      <SectionHeader
        title="Создать профиль проверки"
        subtitle="Сервер заполнит безопасные начальные значения; их можно изменить обычными полями до проверки и публикации."
        level={2}
        size="small"
        spacing="compact"
      />
      {error && <ProfileError error={new Error(error)} />}
      {!canEdit ? (
        <AppPageState
          kind="empty"
          title="Нет права на создание профиля"
          description="Обратитесь к администратору проекта за правом редактирования."
        />
      ) : (
        <section className={styles.presetPanel} aria-labelledby="profile-preset-title">
          <h3 id="profile-preset-title">Выберите назначение</h3>
          <Radio
            checked
            readOnly
            value="RECOMMENDED"
            label="Рекомендуемый — сбалансированный старт для промо, сервисных и winback push-кампаний."
          />
          <p className={styles.muted}>
            Специализированные пресеты появятся после проверки рекомендуемого. Сейчас API честно поддерживает только его.
          </p>
          <div className={styles.createSummary}>
            <strong>Что будет создано</strong>
            <ul>
              <li>Каждая проверка выбирается из общей библиотеки</li>
              <li>Профиль хранит точную версию каждой выбранной проверки</li>
              <li>Промпт и остальные параметры каждой проверки настраиваются в библиотеке</li>
            </ul>
          </div>
          <Button appearance="primary" disabled={busy} onClick={() => { void create(); }}>
            {busy ? 'Создаём…' : 'Создать рекомендуемый черновик'}
          </Button>
        </section>
      )}
    </div>
  );
};

type FormUpdater = (update: (current: PushProfileForm) => PushProfileForm) => void;

const distributedWeights = (count: number): number[] => {
  if (count < 1) return [];
  const base = Math.floor(100 / count);
  return Array.from({ length: count }, (_, index) => (
    base + (index < 100 - base * count ? 1 : 0)
  ));
};

const defaultScoreFormula = (
  bindings: PushProfileForm['evaluatorBindings'],
): PushScoreFormulaDefinition => ({
  schemaVersion: 'push-profile-score-formula-v2',
  reducer: 'WEIGHTED_MEAN',
  groups: [{ groupId: 'QUALITY', label: 'Общее качество', weight: 100, order: 0 }],
  evaluatorWeights: bindings.map((binding, index) => ({
    ...binding,
    groupId: 'QUALITY',
    weight: distributedWeights(bindings.length)[index],
  })),
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 0.9,
  displayBands: [
    { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
    { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
    { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
  ],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
});

const normalizedScoreFormula = (
  formula: PushScoreFormulaDefinition,
  bindings: PushProfileForm['evaluatorBindings'],
): PushScoreFormulaDefinition => {
  if (bindings.length === 0) return formula;
  const exactByCode = new Map(bindings.map(binding => [binding.evaluatorCode, binding]));
  const configured = formula.evaluatorWeights
    .filter(weight => exactByCode.has(weight.evaluatorCode))
    .map(weight => ({
      ...weight,
      evaluatorVersionId: exactByCode.get(weight.evaluatorCode)!.evaluatorVersionId,
    }));
  const configuredCodes = new Set(configured.map(weight => weight.evaluatorCode));
  const fallbackGroup = formula.groups[0]?.groupId ?? 'QUALITY';
  const withNew = [
    ...configured,
    ...bindings.filter(binding => !configuredCodes.has(binding.evaluatorCode)).map(binding => ({
      ...binding,
      groupId: fallbackGroup,
      weight: 1,
    })),
  ];
  const occupiedIds = new Set(withNew.map(weight => weight.groupId));
  let groups = formula.groups.filter(group => occupiedIds.has(group.groupId));
  if (groups.length === 0) {
    groups = [{ groupId: 'QUALITY', label: 'Общее качество', weight: 100, order: 0 }];
  }
  const validGroupIds = new Set(groups.map(group => group.groupId));
  const safeWeights = withNew.map(weight => validGroupIds.has(weight.groupId)
    ? weight
    : { ...weight, groupId: groups[0].groupId });
  const groupWeights = distributedWeights(groups.length);
  groups = groups.map((group, index) => ({
    ...group,
    weight: groupWeights[index],
    order: index,
  }));
  const evaluatorWeights = groups.flatMap(group => {
    const members = safeWeights.filter(weight => weight.groupId === group.groupId);
    const weights = distributedWeights(members.length);
    return members.map((member, index) => ({ ...member, weight: weights[index] }));
  });
  return { ...formula, groups, evaluatorWeights };
};

const ProfileIdentityPanel = ({ form, update }: {
  form: PushProfileForm;
  update: FormUpdater;
}) => (
  <section id="profile-draft-section-identity" className={styles.panel} aria-labelledby="profile-identity-title">
    <div className={styles.panelHeading}>
      <div><span>1</span><h3 id="profile-identity-title">Название и применение</h3></div>
      <p>Кому и для каких push-уведомлений подходит профиль.</p>
    </div>
    <div className={styles.formGrid}>
      <Field label="Название профиля" required>
        <Input
          value={form.name}
          maxLength={160}
          onChange={(_, data) => update((current) => ({ ...current, name: data.value }))}
        />
      </Field>
      <Field label="Описание">
        <Textarea
          value={form.description ?? ''}
          maxLength={1000}
          resize="vertical"
          onChange={(_, data) => update((current) => ({
            ...current,
            description: data.value || null,
          }))}
        />
      </Field>
    </div>
    <div className={styles.scopeGrid}>
      <ProfileCheckboxGroup
        legend="Типы кампаний"
        options={[
          ['PROMO', 'Промо'], ['SERVICE', 'Сервисные'], ['WINBACK', 'Возврат пользователей'],
        ]}
        selected={form.scope.campaignTypes}
        onChange={(values) => update((current) => ({
          ...current,
          scope: { ...current.scope, campaignTypes: values as PushProfileForm['scope']['campaignTypes'] },
        }))}
      />
      <ProfileCheckboxGroup
        legend="Платформы"
        options={[['ANDROID', 'Android'], ['IOS', 'iOS'], ['WEB', 'Web']]}
        selected={form.scope.platforms}
        onChange={(values) => update((current) => ({
          ...current,
          scope: { ...current.scope, platforms: values as PushProfileForm['scope']['platforms'] },
        }))}
      />
      <ProfileCheckboxGroup
        legend="Провайдеры"
        options={[['FCM', 'FCM'], ['APNS', 'APNS'], ['HUAWEI', 'Huawei']]}
        selected={form.scope.providers}
        onChange={(values) => update((current) => ({
          ...current,
          scope: { ...current.scope, providers: values as PushProfileForm['scope']['providers'] },
        }))}
      />
    </div>
    <fieldset className={styles.allowances}>
      <legend>Что допустимо в контенте</legend>
      {([
        ['emojiAllowed', 'Emoji'],
        ['discountsAllowed', 'Скидки'],
        ['freeDeliveryAllowed', 'Бесплатная доставка'],
        ['limitedUrgencyAllowed', 'Ограниченная срочность'],
      ] as const).map(([key, label]) => (
        <label key={key}>
          <input
            type="checkbox"
            checked={form.allowances[key]}
            onChange={(event) => update((current) => ({
              ...current,
              allowances: { ...current.allowances, [key]: event.target.checked },
            }))}
          />
          {label}
        </label>
      ))}
    </fieldset>
  </section>
);

const ProfileCheckboxGroup = ({ legend, options, selected, onChange }: {
  legend: string;
  options: Array<readonly [string, string]>;
  selected: string[];
  onChange: (values: string[]) => void;
}) => (
  <fieldset className={styles.checkboxGroup}>
    <legend>{legend}</legend>
    {options.map(([value, label]) => (
      <label key={value}>
        <input
          type="checkbox"
          checked={selected.includes(value)}
          onChange={(event) => onChange(event.target.checked
            ? [...selected, value]
            : selected.filter((item) => item !== value))}
        />
        {label}
      </label>
    ))}
  </fieldset>
);

const DraftEvaluatorVersionSelect = ({
  projectId,
  evaluator,
  value,
  onChange,
}: {
  projectId: string;
  evaluator: PushEvaluatorSummaryV1;
  value: string;
  onChange: (value: string) => void;
}) => {
  const history = useQuery({
    queryKey: [
      'push-quality',
      'profile-draft-global-evaluator-versions',
      projectId,
      evaluator.evaluatorCode,
    ],
    queryFn: () => getPushEvaluator(projectId, evaluator.evaluatorCode),
    enabled: Boolean(evaluator.versionRef.evaluatorVersionId),
    retry: false,
    ...pushIdentityQuery,
  });
  const versions = history.data?.versionHistory ?? [];

  useEffect(() => {
    if (value || versions.length === 0) return;
    const preferred = versions.find(version => (
      version.evaluatorVersionId === evaluator.versionRef.evaluatorVersionId
    ))
      ?? versions[0];
    if (preferred) onChange(preferred.evaluatorVersionId);
  }, [onChange, value, versions]);

  if (history.isLoading) return <Spinner size="tiny" label="Загружаем версии…" />;
  if (history.isError) {
    return <Text size={200}>Не удалось загрузить сохранённые версии</Text>;
  }
  return (
    <select
      aria-label={`Версия проверки «${evaluator.label}»`}
      value={value}
      onChange={event => onChange(event.target.value)}
    >
      <option value="">Выберите точную версию</option>
      {versions.map(version => (
        <option key={version.evaluatorVersionId} value={version.evaluatorVersionId}>
          {version.policyVersion}
          {version.evaluatorVersionId === evaluator.versionRef.evaluatorVersionId
            ? ' · текущая глобальная'
            : ''}
        </option>
      ))}
    </select>
  );
};

type FormulaGroup = PushScoreFormulaDefinition['groups'][number];
type FormulaMember = PushScoreFormulaDefinition['evaluatorWeights'][number];

const FormulaGroupMembersTable = ({
  group,
  groups,
  members,
  onMoveMember,
  onUpdateWeight,
}: {
  group: FormulaGroup;
  groups: FormulaGroup[];
  members: FormulaMember[];
  onMoveMember: (evaluatorCode: string, groupId: string) => void;
  onUpdateWeight: (evaluatorCode: string, weight: number) => void;
}) => {
  const [search, setSearch] = useState('');
  const visibleMembers = useMemo(() => {
    const query = search.trim().toLocaleLowerCase('ru');
    return query
      ? members.filter(member => member.evaluatorCode.toLocaleLowerCase('ru').includes(query))
      : members;
  }, [members, search]);
  const columns: ColumnDef<FormulaMember>[] = [
    {
      key: 'evaluatorCode',
      label: 'Проверка',
      width: 'minmax(220px, 1.4fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: member => (
        <code className={styles.formulaMemberCode}>{member.evaluatorCode}</code>
      ),
    },
    {
      key: 'groupId',
      label: 'Группа',
      width: 'minmax(200px, 1fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: member => (
        <Select
          aria-label={`Группа проверки ${member.evaluatorCode}`}
          value={member.groupId}
          onChange={event => onMoveMember(member.evaluatorCode, event.target.value)}
        >
          {groups.map(option => (
            <option key={option.groupId} value={option.groupId}>{option.label}</option>
          ))}
        </Select>
      ),
    },
    {
      key: 'weight',
      label: 'Вес в группе, %',
      width: 'minmax(150px, .6fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: member => (
        <Input
          aria-label={`Вес проверки ${member.evaluatorCode}`}
          type="number"
          min={1}
          max={100}
          value={String(member.weight)}
          onChange={(_, data) => onUpdateWeight(member.evaluatorCode, Number(data.value))}
        />
      ),
    },
  ];

  return (
    <PushDataTable
      ariaLabel={`Проверки группы ${group.label}`}
      tableId={`push-profile-draft-formula-${group.groupId}`}
      className={styles.formulaMemberTable}
      data={visibleMembers}
      defaultColumns={columns}
      configurable={false}
      contained
      pagination={false}
      getItemId={member => member.evaluatorCode}
      emptyMessage={search
        ? 'Проверки по заданному запросу не найдены.'
        : 'В этой группе пока нет проверок.'}
      toolbar={{
        className: styles.formulaMemberToolbar,
        left: (
          <SearchInput
            aria-label={`Поиск проверок в группе ${group.label}`}
            value={search}
            onChange={event => setSearch(event.target.value)}
            placeholder="Поиск проверок..."
          />
        ),
        right: (
          <Text size={200} className={styles.evaluatorTableCount}>
            Показано {visibleMembers.length} из {members.length}
          </Text>
        ),
      }}
    />
  );
};

const ScoreFormulaBuilder = ({ projectId, form, update }: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
}) => {
  const [exampleScores, setExampleScores] = useState<Record<string, number>>({});
  const formula = form.scoreFormula;
  const previewScores = Object.fromEntries((formula?.evaluatorWeights ?? []).map(
    weight => [weight.evaluatorCode, exampleScores[weight.evaluatorCode] ?? 0.75],
  ));
  const previewInputValid = Boolean(formula)
    && formula!.groups.reduce((sum, group) => sum + group.weight, 0) === 100
    && formula!.groups.every(group => formula!.evaluatorWeights
      .filter(weight => weight.groupId === group.groupId)
      .reduce((sum, weight) => sum + weight.weight, 0) === 100)
    && formula!.evaluatorWeights.length === form.evaluatorBindings.length
    && formula!.evaluatorWeights.every(weight => form.evaluatorBindings.some(binding => (
      binding.evaluatorCode === weight.evaluatorCode
      && binding.evaluatorVersionId === weight.evaluatorVersionId
    )))
    && Object.values(previewScores).every(score => (
      Number.isFinite(score) && score >= 0 && score <= 1
    ));
  const preview = useQuery({
    queryKey: [
      'push-profile-score-formula-preview',
      projectId,
      formula,
      previewScores,
    ],
    queryFn: () => previewPushProfileScoreFormula(
      projectId,
      formula!,
      previewScores,
    ),
    enabled: Boolean(projectId) && previewInputValid,
    retry: false,
    staleTime: 0,
  });
  if (!formula) {
    return (
      <section className={styles.subPanel} aria-labelledby="score-formula-title">
        <h4 id="score-formula-title">Числовая формула</h4>
        <p className={styles.muted}>
          Объедините проверки в группы, задайте веса и минимальное покрытие.
          Модель возвращает только оценку 0–1, объяснение и доказательства.
        </p>
        <Button
          disabled={form.evaluatorBindings.length === 0}
          onClick={() => update(current => ({
            ...current,
            scoreFormula: defaultScoreFormula(current.evaluatorBindings),
          }))}
        >
          Настроить числовую формулу
        </Button>
      </section>
    );
  }

  const updateFormula = (
    change: (current: PushScoreFormulaDefinition) => PushScoreFormulaDefinition,
  ) => update(current => ({
    ...current,
    scoreFormula: change(current.scoreFormula!),
  }));
  const groupWeightTotal = formula.groups.reduce((sum, group) => sum + group.weight, 0);
  const evaluatorWeightTotal = (groupId: string) => formula.evaluatorWeights
    .filter(weight => weight.groupId === groupId)
    .reduce((sum, weight) => sum + weight.weight, 0);
  const canSplit = formula.groups.some(group => (
    formula.evaluatorWeights.filter(weight => weight.groupId === group.groupId).length > 1
  ));
  return (
    <section className={`${styles.subPanel} ${styles.formulaLabBuilder}`} aria-labelledby="score-formula-title">
      <div className={styles.formulaHeading}>
        <div>
          <h4 id="score-formula-title">Числовая формула</h4>
          <p className={styles.muted}>
            Двухуровневое средневзвешенное: проверки → группы → итог.
            Произвольный код не выполняется.
          </p>
        </div>
        <Button
          appearance="subtle"
          onClick={() => update(current => ({ ...current, scoreFormula: undefined }))}
        >
          Вернуть историческую формулу
        </Button>
      </div>

      <div className={styles.twoColumnSettings}>
        <Field label="Политика неполных результатов">
          <Select
            aria-label="Политика неполных результатов"
            value={formula.missingResultPolicy}
            onChange={event => updateFormula(current => ({
              ...current,
              missingResultPolicy: event.target.value as PushScoreFormulaDefinition['missingResultPolicy'],
            }))}
          >
            <option value="EXCLUDE_WITH_COVERAGE">Исключить из оценки и показать coverage</option>
            <option value="NO_SCORE_IF_INCOMPLETE">Не рассчитывать итог при неполных данных</option>
          </Select>
        </Field>
        <Field label="Минимальное покрытие" hint="Доля 0–1. Ошибка модели снижает coverage, но не становится нулевой оценкой.">
          <Input
            aria-label="Минимальное покрытие формулы"
            type="number"
            min={0.01}
            max={1}
            step={0.01}
            value={String(formula.minimumCoverage)}
            onChange={(_, data) => updateFormula(current => ({
              ...current,
              minimumCoverage: Number(data.value),
            }))}
          />
        </Field>
      </div>

      <div className={styles.weightSummary} data-valid={groupWeightTotal === 100}>
        <strong>{groupWeightTotal}%</strong>
        <span>Сумма весов групп должна быть 100%</span>
        <Button
          disabled={!canSplit || formula.groups.length >= 20}
          onClick={() => updateFormula(current => {
            const source = current.groups.find(group => current.evaluatorWeights
              .filter(weight => weight.groupId === group.groupId).length > 1)!;
            const member = current.evaluatorWeights
              .filter(weight => weight.groupId === source.groupId).at(-1)!;
            const used = new Set(current.groups.map(group => group.groupId));
            let suffix = current.groups.length + 1;
            while (used.has(`GROUP_${suffix}`)) suffix += 1;
            const groupId = `GROUP_${suffix}`;
            return normalizedScoreFormula({
              ...current,
              groups: [...current.groups, {
                groupId,
                label: `Группа ${suffix}`,
                weight: 1,
                order: current.groups.length,
              }],
              evaluatorWeights: current.evaluatorWeights.map(weight => (
                weight.evaluatorCode === member.evaluatorCode
                  ? { ...weight, groupId }
                  : weight
              )),
            }, form.evaluatorBindings);
          })}
        >
          Добавить группу
        </Button>
      </div>

      <div className={styles.formulaOverview} aria-label="Сводка формулы">
        <article>
          <span>Групп</span>
          <strong>{formula.groups.length}</strong>
          <small>Суммарный вес {groupWeightTotal}%</small>
        </article>
        <article>
          <span>Проверок</span>
          <strong>{formula.evaluatorWeights.length}</strong>
          <small>Все проверки закреплены за группами</small>
        </article>
        <article>
          <span>Минимальное покрытие</span>
          <strong>{Math.round(formula.minimumCoverage * 100)}%</strong>
          <small>Ошибки не подменяются нулевой оценкой</small>
        </article>
      </div>

      <div className={styles.formulaGroups}>
        {formula.groups.map(group => {
          const members = formula.evaluatorWeights.filter(
            weight => weight.groupId === group.groupId,
          );
          const memberWeightTotal = evaluatorWeightTotal(group.groupId);
          return (
            <fieldset className={`${styles.groupSelector} ${styles.formulaGroup}`} key={group.groupId}>
              <legend>{group.label}</legend>
              <div className={styles.formulaGroupHeader}>
                <Field label="Код группы">
                  <Input value={group.groupId} readOnly />
                </Field>
                <Field label="Название">
                  <Input
                    aria-label={`Название группы ${group.groupId}`}
                    value={group.label}
                    onChange={(_, data) => updateFormula(current => ({
                      ...current,
                      groups: current.groups.map(candidate => candidate.groupId === group.groupId
                        ? { ...candidate, label: data.value }
                        : candidate),
                    }))}
                  />
                </Field>
                <Field label="Вес группы, %">
                  <Input
                    aria-label={`Вес группы ${group.groupId}`}
                    type="number"
                    min={1}
                    max={100}
                    value={String(group.weight)}
                    onChange={(_, data) => updateFormula(current => ({
                      ...current,
                      groups: current.groups.map(candidate => candidate.groupId === group.groupId
                        ? { ...candidate, weight: Number(data.value) }
                        : candidate),
                    }))}
                  />
                </Field>
                <Button
                  disabled={formula.groups.length === 1}
                  onClick={() => updateFormula(current => {
                    const target = current.groups.find(candidate => candidate.groupId !== group.groupId)!;
                    return normalizedScoreFormula({
                      ...current,
                      groups: current.groups.filter(candidate => candidate.groupId !== group.groupId),
                      evaluatorWeights: current.evaluatorWeights.map(weight => weight.groupId === group.groupId
                        ? { ...weight, groupId: target.groupId }
                        : weight),
                    }, form.evaluatorBindings);
                  })}
                >
                  Удалить группу
                </Button>
              </div>
              <FormulaGroupMembersTable
                group={group}
                groups={formula.groups}
                members={members}
                onMoveMember={(evaluatorCode, targetGroupId) => updateFormula(current => (
                  normalizedScoreFormula({
                    ...current,
                    evaluatorWeights: current.evaluatorWeights.map(weight => (
                      weight.evaluatorCode === evaluatorCode
                        ? { ...weight, groupId: targetGroupId }
                        : weight
                    )),
                  }, form.evaluatorBindings)
                ))}
                onUpdateWeight={(evaluatorCode, nextWeight) => updateFormula(current => ({
                  ...current,
                  evaluatorWeights: current.evaluatorWeights.map(weight => (
                    weight.evaluatorCode === evaluatorCode
                      ? { ...weight, weight: nextWeight }
                      : weight
                  )),
                }))}
              />
              <div className={styles.weightSummary} data-valid={memberWeightTotal === 100}>
                <strong>{memberWeightTotal}%</strong>
                <span>Сумма весов проверок в группе</span>
              </div>
            </fieldset>
          );
        })}
      </div>

      <div className={styles.formulaBands}>
        <h4>Диапазоны отображения</h4>
        {formula.displayBands.map((band, index) => (
          <div className={styles.formulaBand} key={band.bandCode}>
            <code>{band.bandCode}</code>
            <Input
              aria-label={`Название диапазона ${band.bandCode}`}
              value={band.label}
              onChange={(_, data) => updateFormula(current => ({
                ...current,
                displayBands: current.displayBands.map(candidate => candidate.bandCode === band.bandCode
                  ? { ...candidate, label: data.value }
                  : candidate),
              }))}
            />
            <span>{band.lowerInclusive.toFixed(2)} –</span>
            <Input
              aria-label={`Верхняя граница диапазона ${band.bandCode}`}
              type="number"
              min={band.lowerInclusive + 0.01}
              max={1}
              step={0.01}
              value={String(band.upperExclusive)}
              readOnly={index === formula.displayBands.length - 1}
              onChange={(_, data) => {
                const boundary = Number(data.value);
                updateFormula(current => ({
                  ...current,
                  displayBands: current.displayBands.map((candidate, candidateIndex) => {
                    if (candidateIndex === index) return { ...candidate, upperExclusive: boundary };
                    if (candidateIndex === index + 1) return { ...candidate, lowerInclusive: boundary };
                    return candidate;
                  }),
                }));
              }}
            />
          </div>
        ))}
      </div>

      <aside className={styles.formulaResultPanel} aria-label="Результат формулы">
        <div className={styles.formulaResultScore}>
          <span>Предпросмотр результата</span>
          <strong>{preview.data ? preview.data.displayScore : '—'}</strong>
          <small>из 100 · {preview.data?.bandCode ?? 'ожидаем корректную конфигурацию'}</small>
        </div>
        {preview.isFetching && <Spinner size="tiny" label="Пересчитываем на сервере…" />}
        {!previewInputValid && (
          <Text role="status">Исправьте веса: в каждой группе и между группами сумма должна быть 100%.</Text>
        )}
        {preview.isError && (
          <MessageBar intent="error">
            <MessageBarBody>{pushProfileErrorMessage(preview.error)}</MessageBarBody>
          </MessageBar>
        )}
        {preview.data?.groups.map(group => (
          <div className={styles.formulaResultGroup} key={group.groupId}>
            <span>{group.label}</span>
            <strong>{group.displayScore}</strong>
            <small>Вклад {(group.weightedContribution * 100).toFixed(formula.roundingPolicy.displayScale)}</small>
          </div>
        ))}
        {preview.data && <Text size={100}>Расчёт выполнен backend · {preview.data.engineVersion}</Text>}
      </aside>

      <details className={styles.formulaPreview}>
        <summary>Тестовые значения и техническая формула</summary>
        <div className={styles.formulaExample}>
          {formula.evaluatorWeights.map(weight => (
            <Field key={weight.evaluatorCode} label={`Оценка ${weight.evaluatorCode}, 0–1`}>
              <Input
                aria-label={`Пример оценки проверки ${weight.evaluatorCode}`}
                type="number"
                min={0}
                max={1}
                step={0.05}
                value={String(exampleScores[weight.evaluatorCode] ?? 0.75)}
                onChange={(_, data) => setExampleScores(current => ({
                  ...current,
                  [weight.evaluatorCode]: Number(data.value),
                }))}
              />
            </Field>
          ))}
          {!previewInputValid && (
            <Text role="status">Сначала исправьте веса и точные версии формулы.</Text>
          )}
          {preview.isFetching && (
            <Spinner size="tiny" label="Backend рассчитывает пример…" />
          )}
          {preview.isError && (
            <MessageBar intent="error">
              <MessageBarBody>
                Сервер не смог рассчитать пример: {pushProfileErrorMessage(preview.error)}
              </MessageBarBody>
            </MessageBar>
          )}
          {preview.data && (
            <div data-score-formula-server-preview="true">
              <strong>Итог backend: {preview.data.displayScore}</strong>
              <Text>Диапазон: {preview.data.bandCode}</Text>
              {preview.data.groups.map(group => (
                <Text key={group.groupId}>
                  {group.label}: {group.displayScore} · вклад {(
                    group.weightedContribution * 100
                  ).toFixed(formula.roundingPolicy.displayScale)}
                </Text>
              ))}
              <Text size={100}>Digest: {preview.data.formulaDigest}</Text>
            </div>
          )}
        </div>
        <pre>{JSON.stringify(formula, null, 2)}</pre>
      </details>
    </section>
  );
};

/** The profile only selects exact evaluator versions. */
const EvaluatorConfigurationPanel = ({
  projectId,
  form,
  update,
  onContentReady,
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  onContentReady?: () => void;
}) => {
  const [evaluatorSearch, setEvaluatorSearch] = useState('');
  const [evaluatorSelectionFilter, setEvaluatorSelectionFilter] = useState<
    'ALL' | 'SELECTED' | 'NOT_SELECTED'
  >('ALL');
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    queryFn: () => listPushEvaluators(projectId, { limit: 100, lifecycle: 'ACTIVE' }),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const requiredReferenceTypes = useMemo(() => Array.from(new Set(
    (evaluators.data?.items ?? []).flatMap(evaluator => (
      evaluator.requiredReferenceTypes ?? []
    )),
  )).sort(), [evaluators.data?.items]);
  const referenceVersionQueries = useQueries({
    queries: requiredReferenceTypes.map(type => ({
      queryKey: pushProfileKeys.dictionaryVersions(projectId, type),
      queryFn: () => listPushProjectDictionaryVersions(
        projectId,
        type as PushProjectDictionaryType,
      ),
      enabled: Boolean(projectId),
    })),
  });
  const referenceVersionsLoading = referenceVersionQueries.some(query => query.isLoading);

  useEffect(() => {
    if (evaluators.isLoading || referenceVersionsLoading) return;
    onContentReady?.();
  }, [evaluators.isLoading, onContentReady, referenceVersionsLoading]);

  const referenceVersions = new Map(requiredReferenceTypes.map((type, index) => [
    type,
    referenceVersionQueries[index]?.data ?? [],
  ]));
  const selected = new Map(form.evaluatorBindings.map(binding => [
    binding.evaluatorCode,
    binding.evaluatorVersionId,
  ]));
  const visibleEvaluators = useMemo(() => {
    const query = evaluatorSearch.trim().toLocaleLowerCase('ru');
    return (evaluators.data?.items ?? []).filter(evaluator => {
      const matchesSearch = !query || [
        evaluator.label,
        evaluator.description,
        evaluator.evaluatorCode,
        evaluator.familyCode,
      ].some(value => value.toLocaleLowerCase('ru').includes(query));
      const isSelected = selected.has(evaluator.evaluatorCode);
      const matchesSelection = evaluatorSelectionFilter === 'ALL'
        || (evaluatorSelectionFilter === 'SELECTED' && isSelected)
        || (evaluatorSelectionFilter === 'NOT_SELECTED' && !isSelected);
      return matchesSearch && matchesSelection;
    });
  }, [evaluatorSearch, evaluatorSelectionFilter, evaluators.data?.items, selected]);
  const setSelected = (evaluator: PushEvaluatorSummaryV1, enabled: boolean) => {
    const evaluatorVersionId = evaluator.versionRef.evaluatorVersionId;
    if (enabled && !evaluatorVersionId) return;
    update(current => {
      const evaluatorBindings = enabled
        ? [...current.evaluatorBindings, {
          evaluatorCode: evaluator.evaluatorCode,
          evaluatorVersionId,
          referenceBindings: Object.fromEntries(
            (evaluator.requiredReferenceTypes ?? []).flatMap(type => {
              const latest = referenceVersions.get(type)?.[0];
              return latest ? [[type, latest.id]] : [];
            }),
          ),
        }]
        : current.evaluatorBindings.filter(binding => (
          binding.evaluatorCode !== evaluator.evaluatorCode
        ));
      return {
        ...current,
        evaluatorBindings,
        scoreFormula: current.scoreFormula && evaluatorBindings.length > 0
          ? normalizedScoreFormula(current.scoreFormula, evaluatorBindings)
          : undefined,
      };
    });
  };
  const setVersion = (evaluatorCode: string, evaluatorVersionId: string) => {
    update(current => {
      const evaluatorBindings = current.evaluatorBindings.map(binding => (
        binding.evaluatorCode === evaluatorCode
          ? { ...binding, evaluatorVersionId }
          : binding
      ));
      return {
        ...current,
        evaluatorBindings,
        scoreFormula: current.scoreFormula
          ? normalizedScoreFormula(current.scoreFormula, evaluatorBindings)
          : undefined,
      };
    });
  };
  const setReferenceVersion = (
    evaluatorCode: string,
    type: string,
    referenceVersionId: string,
  ) => update(current => ({
    ...current,
    evaluatorBindings: current.evaluatorBindings.map(binding => (
      binding.evaluatorCode === evaluatorCode
        ? {
          ...binding,
          referenceBindings: {
            ...(binding.referenceBindings ?? {}),
            [type]: referenceVersionId,
          },
        }
        : binding
    )),
  }));
  const columns: ColumnDef<PushEvaluatorSummaryV1>[] = [
    {
      key: 'references', label: 'Справочники', width: 'minmax(220px, 1.4fr)',
      sortable: false, visible: true, order: 4,
      render: evaluator => {
        if ((evaluator.requiredReferenceTypes ?? []).length === 0) {
          return <Text size={200}>Не требуются</Text>;
        }
        const binding = form.evaluatorBindings.find(item => (
          item.evaluatorCode === evaluator.evaluatorCode
        ));
        if (!binding) return <Text size={200}>После выбора проверки</Text>;
        return (
          <div className={styles.evaluatorReferenceBindings}>
            {(evaluator.requiredReferenceTypes ?? []).map(type => {
              const versions = referenceVersions.get(type) ?? [];
              return (
                <label key={type}>
                  <span>{type}</span>
                  <select
                    aria-label={`${evaluator.label}: ${type}`}
                    value={binding.referenceBindings?.[type] ?? ''}
                    onChange={event => setReferenceVersion(
                      evaluator.evaluatorCode,
                      type,
                      event.target.value,
                    )}
                  >
                    <option value="">Выберите версию</option>
                    {versions.map(version => (
                      <option key={version.id} value={version.id}>
                        v{version.version} · {version.id.slice(0, 8)}
                      </option>
                    ))}
                  </select>
                </label>
              );
            })}
          </div>
        );
      },
    },
    {
      key: 'selected', label: 'Выбрана', width: CHECKBOX_COLUMN_WIDTH,
      sortable: false, visible: true, order: 0, align: 'center',
      render: evaluator => (
        <input
          type="checkbox"
          aria-label={`Включить проверку «${evaluator.label}»`}
          checked={selected.has(evaluator.evaluatorCode)}
          disabled={!evaluator.versionRef.evaluatorVersionId}
          title={evaluator.versionRef.evaluatorVersionId
            ? undefined
            : 'Проверка выполняется системой всегда и не добавляется в профиль'}
          onChange={event => setSelected(evaluator, event.target.checked)}
        />
      ),
    },
    {
      key: 'label', label: 'Проверка', width: 'minmax(260px, 3fr)',
      sortable: false, visible: true, order: 1,
      render: evaluator => (
        <div className={styles.evaluatorNameCell}>
          <strong>{evaluator.label}</strong>
          <small>{evaluator.description}</small>
        </div>
      ),
    },
    {
      key: 'familyCode', label: 'Группа', width: 'minmax(150px, 1.2fr)',
      sortable: false, visible: true, order: 2,
      render: evaluator => <Text size={200}>{evaluator.familyCode}</Text>,
    },
    {
      key: 'version', label: 'Точная версия', width: 'minmax(240px, 1.5fr)',
      sortable: false, visible: true, order: 3,
      render: evaluator => !evaluator.versionRef.evaluatorVersionId ? (
        <Text size={200}>Выполняется системой всегда</Text>
      ) : selected.has(evaluator.evaluatorCode) ? (
        <DraftEvaluatorVersionSelect
          projectId={projectId}
          evaluator={evaluator}
          value={selected.get(evaluator.evaluatorCode) ?? ''}
          onChange={value => setVersion(evaluator.evaluatorCode, value)}
        />
      ) : <Text size={200}>После выбора</Text>,
    },
  ];

  return (
    <section id="profile-draft-section-evaluators" className={styles.panel} aria-labelledby="profile-evaluator-migration-title">
      <div className={styles.panelHeading}>
        <div><span>2</span><h3 id="profile-evaluator-migration-title">Проверки</h3></div>
        <p>Выберите проверки и их точные версии. Остальные параметры принадлежат выбранной версии проверки.</p>
      </div>
      {evaluators.isLoading ? (
        <Spinner size="tiny" label="Загружаем проверки…" />
      ) : evaluators.isError ? (
        <MessageBar intent="error"><MessageBarBody>{pushProfileErrorMessage(evaluators.error)}</MessageBarBody></MessageBar>
      ) : (
          <PushDataTable
            ariaLabel="Проверки профиля"
            tableId="push-profile-draft-evaluators"
            className={styles.evaluatorTable}
            data={visibleEvaluators}
            defaultColumns={columns}
            configurable={false}
            contained
            pagination={false}
            getItemId={evaluator => evaluator.evaluatorCode}
            emptyMessage={evaluatorSearch || evaluatorSelectionFilter !== 'ALL'
              ? 'Проверки по заданным условиям не найдены.'
              : 'Активных проверок пока нет.'}
            toolbar={{
              className: styles.evaluatorToolbar,
              left: (
                <>
                  <SearchInput
                    aria-label="Поиск проверок профиля"
                    value={evaluatorSearch}
                    onChange={event => setEvaluatorSearch(event.target.value)}
                    placeholder="Поиск проверок..."
                  />
                  <FilterButton
                    tooltip={evaluatorSelectionFilter === 'ALL' ? 'Фильтры' : 'Фильтры: 1'}
                    active={evaluatorSelectionFilter !== 'ALL'}
                    count={evaluatorSelectionFilter === 'ALL' ? 0 : 1}
                    onClearFilters={() => setEvaluatorSelectionFilter('ALL')}
                    dropdown={(
                      <FilterDropdown
                        configs={[{
                          key: 'selection',
                          label: 'Выбор',
                          options: [
                            { value: 'SELECTED', label: 'Выбранные' },
                            { value: 'NOT_SELECTED', label: 'Не выбранные' },
                          ],
                        }]}
                        values={{
                          selection: evaluatorSelectionFilter === 'ALL'
                            ? null
                            : evaluatorSelectionFilter,
                        }}
                        onChange={(_, value) => setEvaluatorSelectionFilter(
                          (value ?? 'ALL') as 'ALL' | 'SELECTED' | 'NOT_SELECTED',
                        )}
                        onClear={() => setEvaluatorSelectionFilter('ALL')}
                      />
                    )}
                  />
                </>
              ),
              right: (
                <Text size={200} className={styles.evaluatorTableCount}>
                  Показано {visibleEvaluators.length} из {evaluators.data?.items.length ?? 0}
                </Text>
              ),
            }}
          />
      )}
    </section>
  );
};

const ProfileFormulaPanel = ({ projectId, form, update }: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
}) => (
  <section id="profile-draft-section-formula" className={styles.panel} aria-labelledby="profile-formula-title">
    <div className={styles.panelHeading}>
      <div><span>3</span><h3 id="profile-formula-title">Формула оценки</h3></div>
      <p>Соберите проверки в группы, задайте веса и сразу проверьте итог на сервере.</p>
    </div>
    <ScoreFormulaBuilder projectId={projectId} form={form} update={update} />
  </section>
);

const ProfileNotice = ({
  tone,
  title,
  icon,
  children,
}: {
  tone: 'informative' | 'warning';
  title?: string;
  icon?: React.ReactNode;
  children: React.ReactNode;
}) => (
  <div
    className={styles.profileNotice}
    data-profile-notice={tone}
    role={tone === 'warning' ? 'alert' : 'note'}
  >
    {icon && <span className={styles.profileNoticeIcon}>{icon}</span>}
    <div className={styles.profileNoticeContent}>
      {title && <strong>{title}</strong>}
      {children}
    </div>
  </div>
);

const DraftValidationPanel = ({ draft, localErrors }: {
  draft: PushProfileDraft;
  localErrors: string[];
}) => (
  <section id="profile-draft-section-publication" className={styles.panel} aria-labelledby="profile-validation-title">
    <div className={styles.panelHeading}>
      <div><span>4</span><h3 id="profile-validation-title">Проверка и публикация</h3></div>
      <p>Сервер повторно проверит форму и неизменяемые контракты.</p>
    </div>
    <div className={styles.validationStatus}>
      <AppStatusBadge tone={statusTone(draft.validationState)}>
        {statusLabel(draft.validationState)}
      </AppStatusBadge>
      <span>Редакция черновика {draft.revision}</span>
    </div>
    {localErrors.length > 0 && (
      <ProfileNotice tone="warning" title="Сначала исправьте форму">
        <ul>{localErrors.map((error) => <li key={error}>{error}</li>)}</ul>
      </ProfileNotice>
    )}
    {draft.validationIssues.length > 0 && (
      <div className={styles.validationIssues}>
        {draft.validationIssues.map((issue, index) => (
          <article key={`${issue.code}-${issue.fieldPath}-${index}`} data-severity={issue.severity}>
            <strong>{issue.message}</strong>
            <span>{issue.fieldPath}</span>
            <p>{issue.correction}</p>
          </article>
        ))}
      </div>
    )}
    <ProfileNotice
      tone="informative"
      icon={<Warning20Regular aria-hidden="true" />}
    >
      <p>
        Публикация остаётся в advisory-режиме: замечания видны пользователю,
        но не блокируют отправку автоматически.
      </p>
    </ProfileNotice>
  </section>
);

const PushProfileDraftView = ({
  projectId,
  draftId,
  resources,
  canEditProfile,
  canPublish,
}: {
  projectId: string;
  draftId: string;
  resources: ReturnType<typeof usePushProfileDraftResources>;
  canEditProfile: boolean;
  canPublish: boolean;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<PushProfileDraft | null>(
    () => resources.draft.data?.resource ?? null,
  );
  const [etag, setEtag] = useState<string | null>(
    () => resources.draft.data?.etag ?? null,
  );
  const [form, setForm] = useState<PushProfileForm | null>(
    () => resources.draft.data?.resource.form ?? null,
  );
  const [formDirty, setFormDirty] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const [navigationActionsTarget, setNavigationActionsTarget] = useState<HTMLElement | null>(null);

  useEffect(() => {
    setNavigationActionsTarget(document.getElementById(PUSH_PROFILE_DRAFT_ACTIONS_ID));
  }, [draftId]);

  useEffect(() => {
    if (!resources.draft.data || formDirty) return;
    setDraft(resources.draft.data.resource);
    setForm(resources.draft.data.resource.form);
    setEtag(resources.draft.data.etag);
  }, [resources.draft.data, formDirty]);

  const alignDeepLinkedSection = useCallback((behavior: ScrollBehavior = 'auto') => {
    if (!window.location.hash) return;
    const panelId = window.location.hash.replace(/^#/, '');
    window.requestAnimationFrame(() => {
      document.getElementById(panelId)?.scrollIntoView?.({
        behavior,
        block: 'start',
      });
    });
  }, []);

  useEffect(() => {
    if (!draft?.id) return;
    alignDeepLinkedSection('smooth');

    const evaluatorPanel = document.getElementById('profile-draft-section-evaluators');
    if (!evaluatorPanel || typeof ResizeObserver === 'undefined') return undefined;

    let settleTimer: number | undefined;
    const observer = new ResizeObserver(() => {
      window.clearTimeout(settleTimer);
      settleTimer = window.setTimeout(() => alignDeepLinkedSection(), 120);
    });
    observer.observe(evaluatorPanel);

    const stopTimer = window.setTimeout(() => {
      observer.disconnect();
      alignDeepLinkedSection();
    }, 5_000);

    return () => {
      observer.disconnect();
      window.clearTimeout(settleTimer);
      window.clearTimeout(stopTimer);
    };
  }, [alignDeepLinkedSection, draft?.id]);

  const update: FormUpdater = (updater) => {
    setForm((current) => current ? updater(current) : current);
    setFormDirty(true);
    setNotice(null);
  };

  const applyDraftEnvelope = (
    envelope: PushProfileEnvelope<PushProfileDraft>,
  ) => {
    setDraft(envelope.resource);
    setForm(envelope.resource.form);
    setEtag(envelope.etag);
    setFormDirty(false);
    queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
  };

  const showMutationError = (caught: unknown) => {
    const problem = mutationError(caught);
    setError(problem.message);
    setConflict(problem.conflict);
  };

  const saveFormInternal = async (currentEtag: string): Promise<string> => {
    if (!form || !draft || !formDirty) return currentEtag;
    const errors = pushProfileFormErrors(form);
    if (errors.length > 0) throw new Error(errors[0]);
    const envelope = await updatePushProfileDraft(
      projectId,
      draft.id,
      currentEtag,
      form,
    );
    applyDraftEnvelope(envelope);
    return envelope.etag;
  };

  const persistAll = async (): Promise<string> => {
    if (!etag) throw new Error('Не удалось определить редакцию черновика. Перезагрузите страницу.');
    const currentEtag = await saveFormInternal(etag);
    setEtag(currentEtag);
    return currentEtag;
  };

  const run = async (name: string, operation: () => Promise<void>) => {
    setBusy(name);
    setError(null);
    setConflict(false);
    setNotice(null);
    try {
      await operation();
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const reloadLatest = async () => {
    setBusy('reload');
    setError(null);
    try {
      const latest = await getPushProfileDraft(projectId, draftId);
      applyDraftEnvelope(latest);
      setConflict(false);
      setNotice('Загружена последняя серверная редакция.');
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const saveForm = () => run('save', async () => {
    await persistAll();
    setNotice('Черновик сохранён на сервере.');
  });

  const validate = () => run('validate', async () => {
    const currentEtag = await persistAll();
    const envelope = await validatePushProfileDraft(
      projectId,
      draftId,
      currentEtag,
      createPushProfileIdempotencyKey('validate'),
    );
    applyDraftEnvelope(envelope);
    setNotice(envelope.resource.validationState === 'VALID'
      ? 'Серверная проверка пройдена. Профиль можно публиковать.'
      : 'Проверка завершена: исправьте отмеченные поля.');
  });

  const publish = () => run('publish', async () => {
    if (!canPublish) return;
    const currentEtag = await persistAll();
    const validation = await validatePushProfileDraft(
      projectId,
      draftId,
      currentEtag,
      createPushProfileIdempotencyKey('validate-before-publish'),
    );
    applyDraftEnvelope(validation);
    if (validation.resource.validationState !== 'VALID') {
      setNotice('Публикация остановлена: серверная проверка нашла ошибки.');
      return;
    }
    const version = await publishPushProfileDraft(
      projectId,
      draftId,
      validation.etag,
      createPushProfileIdempotencyKey('publish'),
    );
    await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
    navigate(pushProfileWithProject(
      `${PUSH_PROFILE_ROOT}/${encodeURIComponent(version.profileFamilyId)}/versions/${version.version}`,
      projectId,
    ));
  });

  const abandon = async () => {
    const confirmed = await confirmAction({
      title: 'Отменить черновик?',
      message: 'Опубликованные версии не изменятся.',
      confirmLabel: 'Отменить черновик',
      cancelLabel: 'Продолжить редактирование',
      tone: 'warning',
    });
    if (!confirmed) return;

    await run('abandon', async () => {
      if (!etag) throw new Error('Не удалось определить редакцию черновика.');
      await abandonPushProfileDraft(
        projectId,
        draftId,
        etag,
        createPushProfileIdempotencyKey('abandon'),
      );
      await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
      navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
    });
  };

  if (resources.draft.isError && !resources.draft.data) {
    return <ProfileError error={resources.draft.error} onRetry={() => { void resources.draft.refetch(); }} />;
  }
  if (resources.draft.isLoading || !draft || !form || !etag) {
    return <ProfileLoading label="Загружаем черновик и сохранённые настройки…" />;
  }
  if (!canEditProfile) {
    return (
      <div className={styles.emptyState}>
        <LockClosed20Regular aria-hidden="true" />
        <h3>Черновик доступен только для чтения</h3>
        <Button onClick={() => navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId))}>
          К списку профилей
        </Button>
      </div>
    );
  }

  const localErrors = pushProfileFormErrors(form);
  return (
    <div className={styles.draftView} data-push-profile-v1-draft={draft.id}>
      {navigationActionsTarget && createPortal(
        <>
          <Button
            disabled={busy !== null || localErrors.length > 0}
            onClick={() => { void validate(); }}
          >
            {busy === 'validate' ? 'Проверяем…' : 'Сохранить и проверить'}
          </Button>
          <Button
            appearance="primary"
            disabled={busy !== null || localErrors.length > 0 || !canPublish}
            onClick={() => { void publish(); }}
          >
            {busy === 'publish' ? 'Публикуем…' : 'Проверить и опубликовать'}
          </Button>
        </>,
        navigationActionsTarget,
      )}
      <header className={styles.editorHeader}>
        <div>
          <Button
            appearance="subtle"
            icon={<ArrowLeft20Regular />}
            onClick={() => navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId))}
          >
            К профилям
          </Button>
          <span className={styles.eyebrow}>Черновик · редакция {draft.revision}</span>
          <h2>{form.name}</h2>
          <p>Все элементы ниже сохраняются через типизированные API-команды.</p>
        </div>
        <div className={styles.headerActions}>
          <Button disabled={busy !== null} onClick={() => { void abandon(); }}>Отменить черновик</Button>
          <Button
            icon={<Save20Regular />}
            disabled={busy !== null || localErrors.length > 0}
            onClick={() => { void saveForm(); }}
          >
            {busy === 'save' ? 'Сохраняем…' : 'Сохранить всё'}
          </Button>
        </div>
      </header>

      {error && (
        <MessageBar intent="error">
          <MessageBarBody>
            <MessageBarTitle>{conflict ? 'Черновик изменён в другом месте' : 'Операция не выполнена'}</MessageBarTitle>
            {error}
            {conflict && (
              <Button size="small" disabled={busy !== null} onClick={() => { void reloadLatest(); }}>
                Загрузить последнюю редакцию
              </Button>
            )}
          </MessageBarBody>
        </MessageBar>
      )}
      {notice && (
        <MessageBar intent={notice.includes('остановлена') || notice.includes('исправьте') ? 'warning' : 'success'}>
          <MessageBarBody>{notice}</MessageBarBody>
        </MessageBar>
      )}

      <ProfileIdentityPanel form={form} update={update} />
      <EvaluatorConfigurationPanel
        projectId={projectId}
        form={form}
        update={update}
        onContentReady={alignDeepLinkedSection}
      />
      <ProfileFormulaPanel projectId={projectId} form={form} update={update} />
      <DraftValidationPanel draft={draft} localErrors={localErrors} />

      <footer className={styles.draftStatusFooter}>
        <div>
          <strong>{formDirty ? 'Есть несохранённые изменения' : 'Все изменения сохранены'}</strong>
          <span>{form.evaluatorBindings.length} проверок с точными версиями</span>
        </div>
        {!canPublish && (
          <span role="note">
            Публикация недоступна: требуется отдельное право на публикацию профиля.
          </span>
        )}
      </footer>
    </div>
  );
};

/**
 * The configurable publication is rendered alongside historical versions
 * while their immutable snapshots remain readable. It never infers a plan
 * from an older form: the user explicitly selects evaluator definitions.
 */
type PublishedEvaluatorBindingRow = PushProfileForm['evaluatorBindings'][number] & {
  evaluator: PushEvaluatorSummaryV1 | null;
};

const PushProfileVersionView = ({
  projectId,
  familyId,
  version,
  canEdit,
}: {
  projectId: string;
  familyId: string;
  version: number;
  canEdit: boolean;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const resources = usePushProfileVersionResources(projectId, familyId, version);
  const evaluators = useQuery({
    queryKey: pushQualityKeys.evaluatorCatalog(projectId, {
      limit: 100,
      lifecycle: 'ALL',
    }),
    queryFn: () => listPushEvaluators(projectId, {
      limit: 100,
      lifecycle: 'ALL',
    }),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retirementReason, setRetirementReason] = useState('SUPERSEDED');

  const run = async (name: string, operation: () => Promise<void>) => {
    setBusy(name);
    setError(null);
    try {
      await operation();
      await Promise.all([
        resources.detail.refetch(),
        resources.versions.refetch(),
        queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) }),
      ]);
    } catch (caught) {
      setError(pushProfileErrorMessage(caught));
    } finally {
      setBusy(null);
    }
  };

  if ((resources.detail.isLoading && !resources.detail.data)
    || (resources.versions.isLoading && !resources.versions.data)) {
    return <ProfileLoading label="Загружаем опубликованную версию…" />;
  }
  if (resources.detail.isError && !resources.detail.data) {
    return <ProfileError error={resources.detail.error} onRetry={() => { void resources.detail.refetch(); }} />;
  }
  if (!resources.detail.data) return null;
  const detail = resources.detail.data;
  const published = detail.version;
  const versions = resources.versions.data ?? [];
  const evaluatorByCode = new Map(
    (evaluators.data?.items ?? []).map((evaluator) => [
      evaluator.evaluatorCode,
      evaluator,
    ]),
  );
  const evaluatorBindingRows: PublishedEvaluatorBindingRow[] = detail.form.evaluatorBindings
    .map((binding) => ({
      ...binding,
      evaluator: evaluatorByCode.get(binding.evaluatorCode) ?? null,
    }));
  const evaluatorBindingColumns: ColumnDef<PublishedEvaluatorBindingRow>[] = [
    {
      key: 'label',
      label: 'Проверка',
      width: 'minmax(260px, 3fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: (binding) => (
        <div className={styles.evaluatorNameCell}>
          <strong>{binding.evaluator?.label ?? binding.evaluatorCode}</strong>
          {binding.evaluator?.description && (
            <small>{binding.evaluator.description}</small>
          )}
        </div>
      ),
    },
    {
      key: 'evaluatorCode',
      label: 'Код',
      width: 'minmax(190px, 1.5fr)',
      sortable: false,
      visible: true,
      order: 1,
      render: (binding) => <code>{binding.evaluatorCode}</code>,
    },
    {
      key: 'familyCode',
      label: 'Группа',
      width: 'minmax(170px, 1.2fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: (binding) => (
        <Text size={200}>
          {binding.evaluator?.familyCode ?? 'Не указана'}
        </Text>
      ),
    },
    {
      key: 'evaluatorVersionId',
      label: 'Точная версия',
      width: 'minmax(300px, 2fr)',
      sortable: false,
      visible: true,
      order: 3,
      render: (binding) => (
        <code title={binding.evaluatorVersionId}>
          {binding.evaluatorVersionId || 'Не зафиксирована'}
        </code>
      ),
    },
  ];
  const versionColumns: ColumnDef<PushProfileVersion>[] = [
    {
      key: 'version',
      label: 'Версия',
      width: 'minmax(110px, 0.7fr)',
      sortable: true,
      visible: true,
      order: 0,
      render: (item) => <strong>Версия {item.version}</strong>,
    },
    {
      key: 'availabilityStatus',
      label: 'Статус',
      width: 'minmax(210px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: (item) => (
        <div className={styles.badgeGroup}>
          <AppStatusBadge tone={statusTone(item.availabilityStatus)}>
            {statusLabel(item.availabilityStatus)}
          </AppStatusBadge>
          {item.defaultProfile && (
            <AppStatusBadge tone="brand">По умолчанию</AppStatusBadge>
          )}
        </div>
      ),
    },
    {
      key: 'publishedAt',
      label: 'Опубликована',
      width: 'minmax(190px, 1.1fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: (item) => (
        <span className={styles.singleLineCell} title={formatDate(item.publishedAt)}>
          {formatDate(item.publishedAt)}
        </span>
      ),
    },
    {
      key: 'actions',
      label: 'Действия',
      width: '56px',
      sortable: false,
      visible: true,
      order: 3,
      align: 'center',
      renderHeader: () => <span className={styles.visuallyHidden}>Действия</span>,
    },
  ];
  const openVersion = (item: PushProfileVersion) => navigate(pushProfileWithProject(
    `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
    projectId,
  ));

  return (
    <div className={styles.versionView} data-push-profile-v1-version={published.version}>
      <header className={styles.editorHeader}>
        <div>
          <span className={styles.eyebrow}>Сохранённая конфигурация · только чтение</span>
          <h2>{published.name}</h2>
          <p>Версия {published.version} · опубликована {formatDate(published.publishedAt)} пользователем {published.publishedBy}</p>
        </div>
        <div className={styles.familyHeader}>
          <AppStatusBadge tone={statusTone(published.availabilityStatus)}>
            {statusLabel(published.availabilityStatus)}
          </AppStatusBadge>
          {published.defaultProfile && (
            <AppStatusBadge tone="brand">По умолчанию</AppStatusBadge>
          )}
        </div>
      </header>
      {error && <ProfileError error={new Error(error)} />}
      <div className={styles.versionLayout}>
        <section className={styles.versionHistory} aria-labelledby="profile-history-title">
          <h3 id="profile-history-title">История версий</h3>
          {resources.versions.isError && <p>Не удалось загрузить историю.</p>}
          <PushDataTable
            ariaLabel={`Версии профиля ${published.name}`}
            tableId="push-profile-v1-version-history"
            className={styles.versionHistoryTable}
            data={versions}
            defaultColumns={versionColumns}
            configurable={false}
            pagination={false}
            getItemId={(item) => item.profileId}
            onRowClick={openVersion}
            detailingIds={new Set([published.profileId])}
            renderActions={(item) => (
              <Button
                size="small"
                appearance="subtle"
                icon={<History20Regular />}
                aria-label={`Открыть версию ${item.version}`}
                title={`Открыть версию ${item.version}`}
                onClick={() => openVersion(item)}
              />
            )}
            emptyMessage="История версий пока пуста."
          />
        </section>
        <main className={styles.versionContent}>
          <section className={styles.panel}>
            <div className={styles.panelHeading}>
              <div><span>1</span><h3>Название и применение</h3></div>
              <p>Кому и для каких push-уведомлений подходит эта версия профиля.</p>
            </div>
            <dl className={styles.compactFacts}>
              <div><dt>Название</dt><dd>{detail.form.name}</dd></div>
              <div><dt>Описание</dt><dd>{detail.form.description || 'Не задано'}</dd></div>
              <div><dt>Типы кампаний</dt><dd>{detail.form.scope.campaignTypes.join(', ') || 'Все'}</dd></div>
              <div><dt>Локали</dt><dd>{detail.form.scope.locales.join(', ') || 'Все'}</dd></div>
              <div><dt>Платформы</dt><dd>{detail.form.scope.platforms.join(', ') || 'Все'}</dd></div>
              <div><dt>Провайдеры</dt><dd>{detail.form.scope.providers.join(', ') || 'Все'}</dd></div>
            </dl>
          </section>
          <section className={styles.panel}>
            <div className={styles.panelHeading}>
              <div><span>2</span><h3>Проверки и версии</h3></div>
              <p>Профиль запускает каждую выбранную проверку отдельно по сохранённой версии.</p>
            </div>
            {evaluators.isError && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Названия части проверок временно недоступны. Точные коды и версии сохранены ниже без потери данных.
                </MessageBarBody>
              </MessageBar>
            )}
            <PushDataTable
              ariaLabel="Проверки и версии"
              tableId="push-profile-v1-published-evaluator-bindings"
              className={styles.evaluatorTable}
              data={evaluatorBindingRows}
              defaultColumns={evaluatorBindingColumns}
              configurable={false}
              framed={false}
              pagination={false}
              getItemId={(binding) => (
                `${binding.evaluatorCode}:${binding.evaluatorVersionId}`
              )}
              emptyMessage="В этой версии профиля проверки не выбраны."
            />
            {detail.form.scoreFormula ? (
              <div className={styles.subPanel}>
                <h4>Сохранённая числовая формула</h4>
                <dl className={styles.compactFacts}>
                  <div>
                    <dt>Движок</dt>
                    <dd>Двухуровневое средневзвешенное</dd>
                  </div>
                  <div>
                    <dt>Минимальное покрытие</dt>
                    <dd>{(detail.form.scoreFormula.minimumCoverage * 100).toFixed(0)}%</dd>
                  </div>
                  <div>
                    <dt>Неполные данные</dt>
                    <dd>{detail.form.scoreFormula.missingResultPolicy}</dd>
                  </div>
                </dl>
                <div className={styles.readonlyChips}>
                  {detail.form.scoreFormula.groups.map(group => (
                    <span key={group.groupId}>
                      {group.label}: {group.weight}%
                    </span>
                  ))}
                </div>
                <details className={styles.formulaPreview}>
                  <summary>Точная конфигурация формулы</summary>
                  <pre>{JSON.stringify(detail.form.scoreFormula, null, 2)}</pre>
                </details>
              </div>
            ) : (
              <Text size={200} className={styles.muted}>
                Эта историческая версия использует прежнее равновесное агрегирование.
              </Text>
            )}
          </section>

          {canEdit && (
            <section className={styles.panel}>
              <div className={styles.panelHeading}><div><span>3</span><h3>Управление версией</h3></div></div>
              <div className={styles.lifecycleActions}>
                <Button
                  disabled={busy !== null}
                  onClick={() => { void run('new-version', async () => {
                    const envelope = await createPushProfileVersionDraft(
                      projectId,
                      familyId,
                      version,
                      createPushProfileIdempotencyKey('new-version'),
                    );
                    navigate(pushProfileWithProject(
                      `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
                      projectId,
                    ));
                  }); }}
                >
                  {busy === 'new-version'
                    ? 'Создаём…'
                    : 'Создать следующую версию'}
                </Button>
                <Button
                  disabled={busy !== null || published.defaultProfile || published.availabilityStatus !== 'PUBLISHED'}
                  onClick={() => { void run('default', async () => {
                    await makeDefaultPushProfileVersion(
                      projectId,
                      familyId,
                      version,
                      createPushProfileIdempotencyKey('make-default'),
                    );
                  }); }}
                >
                  {busy === 'default' ? 'Назначаем…' : 'Использовать по умолчанию'}
                </Button>
                <Field label="Код причины вывода">
                  <Input
                    value={retirementReason}
                    disabled={published.availabilityStatus !== 'PUBLISHED'}
                    onChange={(_, data) => setRetirementReason(data.value.toUpperCase().replace(/[^A-Z0-9_]/g, ''))}
                  />
                </Field>
                <Button
                  disabled={busy !== null || published.availabilityStatus !== 'PUBLISHED' || !retirementReason}
                  onClick={() => { void run('retire', async () => {
                    await retirePushProfileVersion(
                      projectId,
                      familyId,
                      version,
                      retirementReason,
                      createPushProfileIdempotencyKey('retire'),
                    );
                  }); }}
                >
                  {busy === 'retire' ? 'Выводим…' : 'Вывести из использования'}
                </Button>
              </div>
            </section>
          )}
        </main>
      </div>
    </div>
  );
};

export const PushProfileWorkspace: React.FC = () => {
  const { navigate, pathname, search } = useRouter();
  const storedProjectId = useTestCasesStore((state) => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore((state) => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [draftSection, setDraftSection] = useState<PushProfileDraftSection>(() => (
    profileDraftSectionFromHash(window.location.hash)
  ));

  useEffect(() => {
    if (requestedProjectId && requestedProjectId !== projectId) {
      setProjectId(requestedProjectId);
      setStoredProjectId(requestedProjectId);
    }
  }, [projectId, requestedProjectId, setStoredProjectId]);

  const isCatalog = pathname === PUSH_PROFILE_ROOT || pathname === `${PUSH_PROFILE_ROOT}/`;
  const isCreate = pathname === `${PUSH_PROFILE_ROOT}/new`
    || pathname === `${PUSH_PROFILE_ROOT}/new/`;
  const draftMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/drafts\/([^/]+)\/?$/,
  );
  const versionMatch = pathname.match(
    /^\/ai-agent-testing\/push-quality\/profiles\/([^/]+)\/versions\/([1-9][0-9]*)\/?$/,
  );
  const currentDraftId = draftMatch ? decodeURIComponent(draftMatch[1]) : '';
  const foundation = usePushProfileFoundation(projectId);
  const draftResources = usePushProfileDraftResources(projectId, currentDraftId);
  const draftProfileName = draftResources.draft.data?.resource.form.name.trim();

  useEffect(() => {
    if (!draftMatch) return undefined;
    const syncSectionFromHash = () => {
      setDraftSection(profileDraftSectionFromHash(window.location.hash));
    };
    syncSectionFromHash();
    window.addEventListener('hashchange', syncSectionFromHash);
    return () => window.removeEventListener('hashchange', syncSectionFromHash);
  }, [draftMatch?.[1]]);

  const selectDraftSection = (sectionId: string) => {
    const item = PUSH_PROFILE_DRAFT_SECTIONS.find((section) => section.id === sectionId);
    if (!item) return;
    setDraftSection(item.id);
    navigate(`${pathname}${search}#${item.panelId}`);
    window.requestAnimationFrame(() => {
      document.getElementById(item.panelId)?.scrollIntoView?.({
        behavior: 'smooth',
        block: 'start',
      });
    });
  };

  const onProjectChange = (nextProjectId: string) => {
    setProjectId(nextProjectId);
    setStoredProjectId(nextProjectId || null);
    navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, nextProjectId));
  };

  const catalog = foundation.catalog.data;
  const capabilities = foundation.capabilities.data;
  const loading = (foundation.catalog.isLoading && !catalog)
    || (foundation.capabilities.isLoading && !capabilities);
  const error = (!catalog ? foundation.catalog.error : null)
    ?? (!capabilities ? foundation.capabilities.error : null);
  const cachedFoundationError = Boolean(
    (catalog && foundation.catalog.isError)
    || (capabilities && foundation.capabilities.isError),
  );
  const canEditProfile = capabilities
    ? capabilityAllowed(capabilities, 'EDIT_PROFILE')
    : false;
  const canPublish = capabilities
    ? capabilityAllowed(capabilities, 'PUBLISH_PROFILE')
    : false;

  return (
    <PushQualitySectionShell
      activeSection="profiles"
      layout={isCatalog ? 'standard' : 'detail-first'}
      title={draftMatch && draftProfileName
        ? draftProfileName
        : 'Профили проверки'}
      projectId={projectId}
      onProjectChange={onProjectChange}
      contextNavigation={draftMatch ? {
        ariaLabel: 'Разделы черновика профиля',
        selectedValue: draftSection,
        items: [...PUSH_PROFILE_DRAFT_SECTIONS],
        onSelect: selectDraftSection,
      } : undefined}
      navigationActions={isCatalog && canEditProfile ? (
          <Button
            appearance="primary"
            icon={<Add20Regular />}
            onClick={() => navigate(pushProfileWithProject(
              `${PUSH_PROFILE_ROOT}/new`,
              projectId,
            ))}
          >
            Создать профиль
          </Button>
        ) : draftMatch && canEditProfile ? (
          <div
            id={PUSH_PROFILE_DRAFT_ACTIONS_ID}
            className={styles.draftNavigationActionHost}
            role="group"
            aria-label="Действия с черновиком"
          />
        ) : versionMatch ? (
          <Button
            appearance="subtle"
            icon={<ArrowLeft20Regular />}
            onClick={() => navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId))}
          >
            К профилям
          </Button>
        ) : undefined}
      contentClassName={styles.shellContent}
    >
      <div
        className={`${styles.workspace} ${isCatalog ? styles.workspaceCatalog : ''}`}
        data-push-profile-v1-ui="api-backed-v1"
      >
        {cachedFoundationError && (
          <MessageBar intent="warning">
            <MessageBarBody>
              Показаны ранее загруженные данные профилей. Обновление временно недоступно.
            </MessageBarBody>
          </MessageBar>
        )}
        {loading ? (
          <ProfileLoading />
        ) : error ? (
          <ProfileError
            error={error}
            onRetry={() => {
              void foundation.catalog.refetch();
              void foundation.capabilities.refetch();
            }}
          />
        ) : !catalog || !capabilities ? null : isCatalog ? (
          <PushProfileCatalogView
            projectId={projectId}
            catalog={catalog}
            canEdit={canEditProfile}
          />
        ) : isCreate ? (
          <PushProfileCreateView
            projectId={projectId}
            canEdit={canEditProfile}
          />
        ) : draftMatch ? (
          <PushProfileDraftView
            projectId={projectId}
            draftId={currentDraftId}
            resources={draftResources}
            canEditProfile={canEditProfile}
            canPublish={canPublish}
          />
        ) : versionMatch ? (
          <PushProfileVersionView
            projectId={projectId}
            familyId={decodeURIComponent(versionMatch[1])}
            version={Number(versionMatch[2])}
            canEdit={canEditProfile}
          />
        ) : (
          <div className={styles.emptyState}>
            <h3>Страница профиля не найдена</h3>
            <Button onClick={() => navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId))}>
              К профилям
            </Button>
          </div>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushProfileWorkspace;
