import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushFieldset,
  PushInput,
  PushPageState,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
  PushText,
  PushTextarea,
} from './PushQualityPlatformUi';
import {
  ArrowLeft,
  History,
  Lock,
  Plus,
  Save,
} from 'lucide-react';
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ApiError } from '../../api';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { Button, Checkbox } from '../../components/elements';
import {
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  DEFAULT_TABLE_PAGE_SIZE,
  DateCell,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  TABLE_PAGE_SIZE_OPTIONS,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import {
  FilterButton,
  FilterDropdown,
  SearchInput,
} from '../../components/table-toolbar';
import { useNavigationBlocker, useRouter } from '../../hooks/useRouter';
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
  pushProfileFormValidation,
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PushDataTable } from './PushDataTable';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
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
  { id: 'identity', label: 'Название и область применения', panelId: 'profile-draft-section-identity' },
  { id: 'evaluators', label: 'Проверки', panelId: 'profile-draft-section-evaluators' },
  { id: 'formula', label: 'Расчёт оценки', panelId: 'profile-draft-section-formula' },
  { id: 'publication', label: 'Проверка и публикация', panelId: 'profile-draft-section-publication' },
] as const;

type PushProfileDraftSection = (typeof PUSH_PROFILE_DRAFT_SECTIONS)[number]['id'];

const profileDraftSectionFromHash = (hash: string): PushProfileDraftSection => {
  const panelId = hash.replace(/^#/, '');
  return PUSH_PROFILE_DRAFT_SECTIONS.find((item) => item.panelId === panelId)?.id
    ?? 'identity';
};

const scrollProfileDraftSection = (
  panelId: string,
  behavior: ScrollBehavior = 'auto',
): void => {
  const target = document.getElementById(panelId);
  if (!target) return;

  const rail = target.closest<HTMLElement>('aside[aria-label="Сводка профиля"]');
  const railOwnsScroll = Boolean(
    rail
    && (
      window.getComputedStyle(rail).position === 'sticky'
      || rail.scrollHeight > rail.clientHeight + 1
    ),
  );
  const container = railOwnsScroll
    ? rail
    : target.closest<HTMLElement>('[data-push-profile-v1-ui]');
  if (!container) return;

  const containerBounds = container.getBoundingClientRect();
  const targetBounds = target.getBoundingClientRect();
  const top = Math.max(
    0,
    container.scrollTop + targetBounds.top - containerBounds.top - 8,
  );
  if (typeof container.scrollTo === 'function') {
    container.scrollTo({ top, behavior });
  } else {
    container.scrollTop = top;
  }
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

const RU_PLURAL_RULES = new Intl.PluralRules('ru-RU');

const selectedEvaluatorsLabel = (count: number): string => {
  const plural = RU_PLURAL_RULES.select(count);
  const noun = plural === 'one'
    ? 'проверка'
    : plural === 'few'
      ? 'проверки'
      : 'проверок';
  return `${plural === 'one' ? 'Выбрана' : 'Выбрано'} ${count} ${noun}`;
};

const missingResultPolicyLabel = (
  policy: PushScoreFormulaDefinition['missingResultPolicy'],
): string => ({
  EXCLUDE_WITH_COVERAGE: 'Рассчитать по имеющимся результатам и показать покрытие',
  NO_SCORE_IF_INCOMPLETE: 'Не рассчитывать итоговую оценку',
}[policy] ?? policy);

const statusLabel = (status: string): string => ({
  DRAFT: 'Черновик',
  PUBLISHED: 'Опубликован',
  RETIRED: 'Выведен из использования',
  ABANDONED: 'Черновик отменён',
  DIRTY: 'Изменения не проверены',
  VALID: 'Можно публиковать',
  INVALID: 'Требуются исправления',
}[status] ?? status);

const statusTone = (status: string): PushStatusTone => ({
  DRAFT: 'warning',
  PUBLISHED: 'success',
  RETIRED: 'neutral',
  ABANDONED: 'neutral',
  DIRTY: 'warning',
  VALID: 'success',
  INVALID: 'danger',
}[status] as PushStatusTone | undefined) ?? 'neutral';

const tableStatusTone = (status: string): TableStatusTone => {
  const tone = statusTone(status);
  if (tone === 'brand') return 'accent';
  if (tone === 'informative') return 'info';
  return tone;
};

const validationFieldLabel = (fieldPath: string): string => {
  const labels: Array<[string, string]> = [
    ['evaluatorBindings', 'Проверки'],
    ['scoreFormula', 'Расчёт оценки'],
    ['allowances', 'Допустимый контент'],
    ['description', 'Описание'],
    ['name', 'Название профиля'],
  ];
  return labels.find(([path]) => (
    fieldPath === path
    || fieldPath.startsWith(`${path}.`)
    || fieldPath.startsWith(`${path}[`)
  ))?.[1] ?? 'Настройки профиля';
};

const ProfileLoading = ({ label = 'Загружаем профили…' }) => (
  <PushPageState kind="loading" title={label} />
);

const ProfileError = ({ error, onRetry }: { error: unknown; onRetry?: () => void }) => (
  <PushPageState
    kind="error"
    title="Не удалось загрузить данные профилей"
    description={pushProfileErrorMessage(error)}
    actionLabel={onRetry ? 'Повторить загрузку' : undefined}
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
    field: 'name',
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
  const familyHref = (family: PushProfileFamily): string | null => {
    if (family.draftId) {
      return pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(family.draftId)}`,
        projectId,
      );
    }
    if (family.latestVersion) {
      return pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
          + `/versions/${family.latestVersion}`,
        projectId,
      );
    }
    return null;
  };
  const openFamily = (family: PushProfileFamily) => {
    const href = familyHref(family);
    if (href) navigate(href);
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
      width: 'minmax(220px, 1fr)',
      sortable: true,
      visible: true,
      order: 1,
      render: (family) => (
        <PushQualityNavigationLink
          className={styles.profileNameLink}
          href={familyHref(family) ?? '#'}
          title={family.name}
          onClick={(event) => {
            event.stopPropagation();
          }}
          onNavigate={() => openFamily(family)}
        >
          {family.name}
        </PushQualityNavigationLink>
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      width: 'minmax(280px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 2,
      render: (family) => (
        <span className={styles.profileDescription} title={family.description}>
          {family.description || '—'}
        </span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 3,
      render: (family) => (
        <TableStatusBadge
          tone={tableStatusTone(family.status)}
          data-status={family.status}
          title={statusLabel(family.status)}
        >
          {statusLabel(family.status)}
        </TableStatusBadge>
      ),
    },
    {
      key: 'latestVersion',
      label: 'Версия',
      width: '72px',
      sortable: true,
      visible: true,
      order: 4,
      align: 'right',
      render: (family) => family.latestVersion ? `v${family.latestVersion}` : '—',
    },
    {
      key: 'defaultProfile',
      label: 'Назначение',
      width: '112px',
      sortable: true,
      visible: true,
      order: 5,
      render: (family) => family.defaultProfile
        ? <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
        : '—',
    },
    {
      key: 'createdAt',
      label: 'Создано',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 6,
      stretch: false,
      render: (family) => <DateCell date={family.createdAt} includeTime />,
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 7,
      stretch: false,
      render: (family) => <DateCell date={family.updatedAt} includeTime />,
    },
    {
      key: 'actions',
      label: 'Действия',
      width: '48px',
      sortable: false,
      visible: true,
      order: 8,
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
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Показаны ранее загруженные профили. Обновление временно недоступно.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <PushDataTable
        ariaLabel="Профили проверок"
        tableId="push-profile-v1-catalog"
        columnOrderRevision={2}
        columnVisibilityRevision={2}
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
        emptyMessage="Профилей пока нет. Создайте профиль, выберите проверки и опубликуйте его."
        renderActions={(family) => (
          <div className={styles.rowActions}>
            {family.draftId && canEdit && (
              <Button
                as="a"
                href={pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(family.draftId)}`,
                  projectId,
                )}
                size="small"
                appearance="subtle"
                icon={<Save />}
                aria-label="Открыть черновик"
                title="Открыть черновик"
                onClick={(event) => event.stopPropagation()}
              />
            )}
            {family.latestVersion && (!family.draftId || !canEdit) && (
              <Button
                as="a"
                href={pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
                    + `/versions/${family.latestVersion}`,
                  projectId,
                )}
                size="small"
                appearance="subtle"
                icon={<History />}
                aria-label="История и настройки"
                title="История и настройки"
                onClick={(event) => event.stopPropagation()}
              />
            )}
            {family.latestVersion && family.draftId && canEdit && (
              <Button
                as="a"
                href={pushProfileWithProject(
                  `${PUSH_PROFILE_ROOT}/${encodeURIComponent(family.profileFamilyId)}`
                    + `/versions/${family.latestVersion}`,
                  projectId,
                )}
                size="small"
                appearance="subtle"
                icon={<History />}
                aria-label={`История и настройки профиля ${family.name}`}
                title="История и настройки"
                onClick={(event) => event.stopPropagation()}
              />
            )}
          </div>
        )}
        toolbar={{
          className: styles.catalogToolbar,
          left: (
            <>
              <SearchInput
                aria-label="Поиск профилей"
                value={search}
                onChange={setSearch}
                placeholder="Найти профиль…"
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
        }}
      />

    </div>
  );
};

type FormUpdater = (update: (current: PushProfileForm) => PushProfileForm) => void;
type DraftNotice = { intent: 'success' | 'warning'; message: string };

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
  if (configured.length === 0) return defaultScoreFormula(bindings);
  const occupiedIds = new Set(configured.map(weight => weight.groupId));
  let groups = formula.groups.filter(group => occupiedIds.has(group.groupId));
  if (groups.length === 0) {
    groups = [{ groupId: 'QUALITY', label: 'Общее качество', weight: 100, order: 0 }];
  }
  const validGroupIds = new Set(groups.map(group => group.groupId));
  const safeWeights = configured.map(weight => validGroupIds.has(weight.groupId)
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

const ProfileIdentityPanel = ({ form, update, validation }: {
  form: PushProfileForm;
  update: FormUpdater;
  validation: ReturnType<typeof pushProfileFormValidation>;
}) => (
  <section
    id="profile-draft-section-identity"
    className={`${styles.panel} ${styles.identityPanel}`}
    aria-labelledby="profile-identity-title"
  >
    <div className={styles.panelHeading}>
      <div><h3 id="profile-identity-title">Название профиля</h3></div>
      <p>Укажите понятное название и описание набора проверок.</p>
    </div>
    <div className={styles.formGrid}>
      <PushField
        label="Название профиля"
        required
        validationMessage={validation.fieldErrors.name?.[0]}
        validationState={validation.fieldErrors.name ? 'error' : 'none'}
      >
        <PushInput
          value={form.name}
          maxLength={160}
          onChange={(_, data) => update((current) => ({ ...current, name: data.value }))}
        />
      </PushField>
      <PushField label="Описание">
        <PushTextarea
          value={form.description ?? ''}
          maxLength={1000}
          resize="vertical"
          onChange={(_, data) => update((current) => ({
            ...current,
            description: data.value || null,
          }))}
        />
      </PushField>
    </div>
    <div className={styles.identityCoverage}>
      <PushFieldset legend="Допустимый контент" className={styles.allowances}>
        <div className={styles.allowanceOptions}>
          {([
            ['emojiAllowed', 'Emoji'],
            ['discountsAllowed', 'Скидки'],
            ['freeDeliveryAllowed', 'Бесплатная доставка'],
            ['limitedUrgencyAllowed', 'Ограниченная срочность'],
          ] as const).map(([key, label]) => (
            <Checkbox
              key={key}
              checked={form.allowances[key]}
              onChange={(event) => update((current) => ({
                ...current,
                allowances: { ...current.allowances, [key]: event.target.checked },
              }))}
            >
              {label}
            </Checkbox>
          ))}
        </div>
      </PushFieldset>
    </div>
  </section>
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

  if (history.isLoading) return <PushSpinner size="tiny" label="Загружаем версии…" />;
  if (history.isError) {
    return <PushText size={200}>Не удалось загрузить сохранённые версии</PushText>;
  }
  return (
    <select
      aria-label={`Версия проверки «${evaluator.label}»`}
      value={value}
      onChange={event => onChange(event.target.value)}
    >
      <option value="">Выберите версию</option>
      {versions.map(version => (
        <option key={version.evaluatorVersionId} value={version.evaluatorVersionId}>
          {version.policyVersion}
          {version.evaluatorVersionId === evaluator.versionRef.evaluatorVersionId
            ? ' · текущая'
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
        <PushSelect
          aria-label={`Группа проверки ${member.evaluatorCode}`}
          value={member.groupId}
          onChange={event => onMoveMember(member.evaluatorCode, event.target.value)}
        >
          {groups.map(option => (
            <option key={option.groupId} value={option.groupId}>{option.label}</option>
          ))}
        </PushSelect>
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
        <PushInput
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
      responsiveCards
      getItemId={member => member.evaluatorCode}
      emptyMessage={search
        ? 'В этой группе нет проверки с таким кодом.'
        : 'В группе нет проверок. Перенесите сюда проверку из другой группы.'}
      toolbar={{
        className: styles.formulaMemberToolbar,
        left: (
          <SearchInput
            aria-label={`Поиск проверок в группе ${group.label}`}
            value={search}
            onChange={setSearch}
            placeholder="Найти по коду…"
          />
        ),
        right: (
          <PushText size={200} className={styles.evaluatorTableCount}>
            Показано {visibleMembers.length} из {members.length}
          </PushText>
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
        <h4 id="score-formula-title">Расчёт итоговой оценки</h4>
        <p className={styles.muted}>
          Объедините проверки в группы и задайте их влияние на итог.
          Оценка рассчитывается по шкале от 0 до 1; объяснения и подтверждения сохраняются отдельно.
        </p>
        <Button
          disabled={form.evaluatorBindings.length === 0}
          onClick={() => update(current => ({
            ...current,
            scoreFormula: defaultScoreFormula(current.evaluatorBindings),
          }))}
        >
          Настроить расчёт оценки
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
  const previewBandLabel = preview.data
    ? formula.displayBands.find(band => band.bandCode === preview.data?.bandCode)?.label
      ?? preview.data.bandCode
    : null;
  return (
    <section className={`${styles.subPanel} ${styles.formulaLabBuilder}`} aria-labelledby="score-formula-title">
      <div className={styles.formulaHeading}>
        <div>
          <h4 id="score-formula-title">Расчёт итоговой оценки</h4>
          <p className={styles.muted}>
            Итог зависит от веса проверок внутри групп и веса самих групп.
          </p>
        </div>
        <Button
          appearance="subtle"
          onClick={() => update(current => ({ ...current, scoreFormula: undefined }))}
        >
          Вернуться к равным весам
        </Button>
      </div>

      <div className={styles.twoColumnSettings}>
        <PushField label="Если часть проверок не вернула результат">
          <PushSelect
            aria-label="Как учитывать проверки без результата"
            value={formula.missingResultPolicy}
            onChange={event => updateFormula(current => ({
              ...current,
              missingResultPolicy: event.target.value as PushScoreFormulaDefinition['missingResultPolicy'],
            }))}
          >
            <option value="EXCLUDE_WITH_COVERAGE">Рассчитать по имеющимся</option>
            <option value="NO_SCORE_IF_INCOMPLETE">Не рассчитывать итоговую оценку</option>
          </PushSelect>
        </PushField>
        <PushField
          label="Минимальное покрытие (от 0 до 1)"
          hint="Покрытие — доля проверок с результатом. Ошибка проверки уменьшает покрытие, но не считается нулевой оценкой."
        >
          <PushInput
            aria-label="Минимальное покрытие расчёта оценки"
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
        </PushField>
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

      <div className={styles.formulaOverview} aria-label="Сводка расчёта оценки">
        <article>
          <span>Групп</span>
          <strong>{formula.groups.length}</strong>
          <small>Суммарный вес {groupWeightTotal}%</small>
        </article>
        <article>
          <span>Проверок</span>
          <strong>{formula.evaluatorWeights.length}</strong>
          <small>Распределены по группам</small>
        </article>
        <article>
          <span>Минимальное покрытие</span>
          <strong>{Math.round(formula.minimumCoverage * 100)}%</strong>
          <small>Порог для расчёта итога</small>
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
                <PushField label="Служебный код группы">
                  <PushInput value={group.groupId} readOnly />
                </PushField>
                <PushField label="Название группы">
                  <PushInput
                    aria-label={`Название группы ${group.groupId}`}
                    value={group.label}
                    onChange={(_, data) => updateFormula(current => ({
                      ...current,
                      groups: current.groups.map(candidate => candidate.groupId === group.groupId
                        ? { ...candidate, label: data.value }
                        : candidate),
                    }))}
                  />
                </PushField>
                <PushField label="Вес группы, %">
                  <PushInput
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
                </PushField>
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
        <h4>Диапазоны итоговой оценки</h4>
        {formula.displayBands.map((band, index) => (
          <div className={styles.formulaBand} key={band.bandCode}>
            <code>{band.bandCode}</code>
            <PushInput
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
            <PushInput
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

      <aside className={styles.formulaResultPanel} aria-label="Предпросмотр итоговой оценки">
        <div className={styles.formulaResultScore}>
          <span>Предпросмотр оценки</span>
          <strong>{preview.data ? preview.data.displayScore : '—'}</strong>
          <small>
            {preview.data
              ? `из 100 · ${previewBandLabel}`
              : 'Настройте расчёт для предпросмотра'}
          </small>
        </div>
        {preview.isFetching && <PushSpinner size="tiny" label="Пересчитываем оценку…" />}
        {!previewInputValid && (
          <PushText role="status">
            Проверьте версии, веса и тестовые значения. Сумма весов должна быть 100%,
            а оценки — от 0 до 1.
          </PushText>
        )}
        {preview.isError && (
          <PushFeedbackBanner intent="error" title="Не удалось пересчитать оценку">
            <PushFeedbackBody>
              {pushProfileErrorMessage(preview.error)} Измените настройки и попробуйте снова.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {preview.data?.groups.map(group => (
          <div className={styles.formulaResultGroup} key={group.groupId}>
            <span>{group.label}</span>
            <strong>{group.displayScore}</strong>
            <small>
              Вклад в итог: {(group.weightedContribution * 100).toLocaleString('ru-RU', {
                maximumFractionDigits: formula.roundingPolicy.displayScale,
              })}
            </small>
          </div>
        ))}
      </aside>

      <details className={styles.formulaPreview}>
        <summary>Проверка на примере и технические данные</summary>
        <div className={styles.formulaExample}>
          {formula.evaluatorWeights.map(weight => (
            <PushField key={weight.evaluatorCode} label={`Оценка ${weight.evaluatorCode}, 0–1`}>
              <PushInput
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
            </PushField>
          ))}
          {!previewInputValid && (
            <PushText role="status">
              Проверьте версии, веса и тестовые значения перед расчётом примера.
            </PushText>
          )}
          {preview.isFetching && (
            <PushSpinner size="tiny" label="Рассчитываем пример…" />
          )}
          {preview.isError && (
            <PushFeedbackBanner intent="error" title="Не удалось рассчитать пример">
              <PushFeedbackBody>
                {pushProfileErrorMessage(preview.error)} Проверьте настройки и попробуйте снова.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {preview.data && (
            <div data-score-formula-server-preview="true">
              <strong>Итоговая оценка: {preview.data.displayScore}</strong>
              <PushText>Диапазон: {previewBandLabel}</PushText>
              {preview.data.groups.map(group => (
                <PushText key={group.groupId}>
                  {group.label}: {group.displayScore} · вклад в итог {(
                    group.weightedContribution * 100
                  ).toLocaleString('ru-RU', {
                    maximumFractionDigits: formula.roundingPolicy.displayScale,
                  })}
                </PushText>
              ))}
              <PushText size={100}>Версия расчёта: {preview.data.engineVersion}</PushText>
              <PushText size={100}>Контрольная сумма: {preview.data.formulaDigest}</PushText>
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
  validationMessages = [],
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  onContentReady?: () => void;
  validationMessages?: string[];
}) => {
  const [evaluatorSearch, setEvaluatorSearch] = useState('');
  const [evaluatorSelectionFilter, setEvaluatorSelectionFilter] = useState<
    'ALL' | 'SELECTED' | 'NOT_SELECTED'
  >('ALL');
  const [paginationTarget, setPaginationTarget] = useState<HTMLElement | null>(null);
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
  const selected = useMemo(() => new Map(form.evaluatorBindings.map(binding => [
    binding.evaluatorCode,
    binding.evaluatorVersionId,
  ])), [form.evaluatorBindings]);
  const selectedIds = useMemo(() => new Set(selected.keys()), [selected]);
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
  const evaluatorsByCode = useMemo(() => new Map(
    (evaluators.data?.items ?? []).map(evaluator => [evaluator.evaluatorCode, evaluator]),
  ), [evaluators.data?.items]);
  const setSelectedIds = (nextSelectedIds: Set<string>) => {
    update(current => {
      const currentBindings = new Map(current.evaluatorBindings.map(binding => [
        binding.evaluatorCode,
        binding,
      ]));
      const evaluatorBindings = Array.from(nextSelectedIds).flatMap(evaluatorCode => {
        const evaluator = evaluatorsByCode.get(evaluatorCode);
        if (!evaluator) return [];
        const existing = currentBindings.get(evaluatorCode);
        if (existing) return [existing];
        const evaluatorVersionId = evaluator?.versionRef.evaluatorVersionId;
        if (!evaluatorVersionId) return [];
        return [{
          evaluatorCode,
          evaluatorVersionId,
          referenceBindings: Object.fromEntries(
            (evaluator.requiredReferenceTypes ?? []).flatMap(type => {
              const latest = referenceVersions.get(type)?.[0];
              return latest ? [[type, latest.id]] : [];
            }),
          ),
        }];
      });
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
      const evaluator = evaluatorsByCode.get(evaluatorCode);
      const requiredReferenceTypes = evaluator?.versionRef.evaluatorVersionId
        === evaluatorVersionId
        ? new Set(evaluator.requiredReferenceTypes ?? [])
        : new Set<string>();
      const evaluatorBindings = current.evaluatorBindings.map(binding => (
        binding.evaluatorCode === evaluatorCode
          ? {
            ...binding,
            evaluatorVersionId,
            referenceBindings: Object.fromEntries(
              Object.entries(binding.referenceBindings ?? {}).filter(([type]) => (
                requiredReferenceTypes.has(type)
              )),
            ),
          }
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
      key: 'references', label: 'Связанные справочники', width: 'minmax(220px, 1.4fr)',
      sortable: false, visible: true, order: 5,
      render: evaluator => {
        if ((evaluator.requiredReferenceTypes ?? []).length === 0) {
          return <PushText size={200}>Не требуются</PushText>;
        }
        const binding = form.evaluatorBindings.find(item => (
          item.evaluatorCode === evaluator.evaluatorCode
        ));
        if (!binding) return <PushText size={200}>Сначала выберите проверку</PushText>;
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
      key: 'checkbox', label: 'Выбор', width: CHECKBOX_COLUMN_WIDTH,
      sortable: false, visible: true, order: 0, align: 'center',
    },
    {
      key: 'label', label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName, width: 'minmax(180px, 1.25fr)',
      sortable: false, visible: true, order: 1,
      render: evaluator => <span>{evaluator.label}</span>,
    },
    {
      key: 'description', label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription, width: 'minmax(240px, 2fr)',
      sortable: false, visible: true, order: 2,
      render: evaluator => <PushText size={200}>{evaluator.description}</PushText>,
    },
    {
      key: 'familyCode', label: 'Группа', width: 'minmax(150px, 1.2fr)',
      sortable: false, visible: true, order: 3,
      render: evaluator => <PushText size={200}>{evaluator.familyCode}</PushText>,
    },
    {
      key: 'version', label: 'Версия проверки', width: 'minmax(240px, 1.5fr)',
      sortable: false, visible: true, order: 4,
      render: evaluator => !evaluator.versionRef.evaluatorVersionId ? (
        <PushText size={200}>Входит в профиль автоматически</PushText>
      ) : selected.has(evaluator.evaluatorCode) ? (
        <DraftEvaluatorVersionSelect
          projectId={projectId}
          evaluator={evaluator}
          value={selected.get(evaluator.evaluatorCode) ?? ''}
          onChange={value => setVersion(evaluator.evaluatorCode, value)}
        />
      ) : <PushText size={200}>Сначала выберите проверку</PushText>,
    },
  ];

  return (
    <section
      id="profile-draft-section-evaluators"
      className={`${styles.panel} table-section-shell`}
      data-table-section="true"
      aria-labelledby="profile-evaluator-migration-title"
    >
      <div
        className={`${styles.panelHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <div><h3 id="profile-evaluator-migration-title">Проверки</h3></div>
        <div
          ref={setPaginationTarget}
          className="table-section-heading-pagination-target"
        />
      </div>
      <p className={styles.panelDescription}>
        Выберите проверки и версии, которые войдут в профиль.
        Настройки каждой проверки берутся из выбранной версии.
      </p>
      {validationMessages.length > 0 && (
        <PushFeedbackBanner intent="warning" title="Выберите проверки">
          <PushFeedbackBody>
            {validationMessages.join(' ')}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {evaluators.isLoading ? (
        <PushSpinner size="tiny" label="Загружаем проверки…" />
      ) : evaluators.isError ? (
        <PushFeedbackBanner intent="error" title="Не удалось загрузить проверки">
          <PushFeedbackBody>
            {pushProfileErrorMessage(evaluators.error)} Повторите загрузку страницы.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      ) : (
          <PushDataTable
            ariaLabel="Проверки профиля"
            tableId="push-profile-draft-evaluators"
            className={styles.evaluatorTable}
            data={visibleEvaluators}
            defaultColumns={columns}
            configurable
            columnSettingsIconOnly
            contained
            responsiveCards
            stablePaginationHeight
            pagination={{
              initialPageSize: 10,
              pageSizeOptions: [10, 20, 50, 100],
              storageKey: 'push-profile-draft-evaluators-page-size-v1',
              showSummaryLabel: false,
              variant: 'numbered',
              placement: 'header',
            }}
            paginationClassName="table-section-heading-pagination"
            paginationTarget={paginationTarget}
            getItemId={evaluator => evaluator.evaluatorCode}
            selectedIds={selectedIds}
            onSelectIds={setSelectedIds}
            emptyMessage={evaluatorSearch || evaluatorSelectionFilter !== 'ALL'
              ? 'По этому запросу и фильтру ничего не найдено. Измените условия поиска.'
              : 'В библиотеке нет активных проверок. Сначала добавьте или активируйте проверку.'}
            toolbar={{
              className: styles.evaluatorToolbar,
              left: (
                <>
                  <SearchInput
                    aria-label="Поиск проверок по названию, описанию или коду"
                    value={evaluatorSearch}
                    onChange={setEvaluatorSearch}
                    placeholder="Название, описание или код…"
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
                            { value: 'NOT_SELECTED', label: 'Невыбранные' },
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
                <PushText size={200} className={styles.evaluatorTableCount}>
                  {selectedEvaluatorsLabel(selected.size)}
                </PushText>
              ),
            }}
          />
      )}
    </section>
  );
};

const ProfileFormulaPanel = ({
  projectId,
  form,
  update,
  validationMessages = [],
}: {
  projectId: string;
  form: PushProfileForm;
  update: FormUpdater;
  validationMessages?: string[];
}) => (
  <section id="profile-draft-section-formula" className={styles.panel} aria-labelledby="profile-formula-title">
    <div className={styles.panelHeading}>
      <div><h3 id="profile-formula-title">Расчёт оценки</h3></div>
      <p>Настройте вклад проверок в итоговую оценку и проверьте результат на примере.</p>
    </div>
    {validationMessages.length > 0 && (
      <PushFeedbackBanner intent="warning" title="Исправьте расчёт оценки">
        <PushFeedbackBody>
          {validationMessages.join(' ')}
        </PushFeedbackBody>
      </PushFeedbackBanner>
    )}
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
  <section
    id="profile-draft-section-publication"
    className={styles.draftSummarySection}
    aria-labelledby="profile-validation-title"
  >
    <div className={styles.panelHeading}>
      <div><h3 id="profile-validation-title">Проверка и публикация</h3></div>
      <p>Перед публикацией изменения сохранятся, а профиль будет проверен ещё раз.</p>
    </div>
    <div className={styles.validationStatus}>
      <PushStatusBadge tone={statusTone(draft.validationState)}>
        {statusLabel(draft.validationState)}
      </PushStatusBadge>
      <span>Редакция черновика: {draft.revision}</span>
    </div>
    {localErrors.length > 0 && (
      <ProfileNotice tone="warning" title="Исправьте обязательные настройки">
        <ul>{localErrors.map((error) => <li key={error}>{error}</li>)}</ul>
      </ProfileNotice>
    )}
    {draft.validationIssues.length > 0 && (
      <div className={styles.validationIssues}>
        {draft.validationIssues.map((issue, index) => (
          <article key={`${issue.code}-${issue.fieldPath}-${index}`} data-severity={issue.severity}>
            <strong>{issue.message}</strong>
            <span>{validationFieldLabel(issue.fieldPath)}</span>
            <p>{issue.correction}</p>
          </article>
        ))}
      </div>
    )}
      <ProfileNotice
        tone="informative"
        icon={<Lock aria-hidden="true" />}
      >
        <p>
          После публикации эта версия станет неизменяемой.
          Для новых правок потребуется создать следующий черновик.
        </p>
    </ProfileNotice>
  </section>
);

const ProfileDraftSummary = ({
  draft,
  form,
  formDirty,
  localErrors,
  busy,
  canPublish,
  onSave,
  onAbandon,
}: {
  draft: PushProfileDraft;
  form: PushProfileForm;
  formDirty: boolean;
  localErrors: string[];
  busy: string | null;
  canPublish: boolean;
  onSave: () => void | Promise<void>;
  onAbandon: () => void | Promise<void>;
}) => {
  const groupCount = form.scoreFormula?.groups.length ?? 0;
  const groupWeight = form.scoreFormula?.groups.reduce(
    (sum, group) => sum + group.weight,
    0,
  ) ?? 0;
  const minimumCoverage = form.scoreFormula
    ? `${(form.scoreFormula.minimumCoverage * 100).toLocaleString('ru-RU')}%`
    : 'Не настроено';
  const readinessState = localErrors.length > 0 ? 'INVALID' : draft.validationState;

  return (
    <>
      <section
        className={styles.draftSummarySection}
        aria-labelledby="profile-draft-summary-title"
      >
        <div className={styles.draftSummaryHeading}>
          <h2 id="profile-draft-summary-title">Сводка профиля</h2>
          <PushStatusBadge tone={statusTone(readinessState)}>
            {statusLabel(readinessState)}
          </PushStatusBadge>
        </div>
        <p
          className={styles.draftSaveState}
          data-dirty={formDirty || undefined}
          role="status"
          aria-live="polite"
        >
          {formDirty ? 'Изменения не сохранены' : 'Черновик сохранён'}
        </p>
        <dl className={styles.draftSummaryFacts}>
          <div><dt>Редакция</dt><dd>{draft.revision}</dd></div>
          <div><dt>Проверок</dt><dd>{form.evaluatorBindings.length}</dd></div>
          <div><dt>Групп</dt><dd>{groupCount}</dd></div>
          <div><dt>Сумма весов групп</dt><dd>{groupCount > 0 ? `${groupWeight}%` : '—'}</dd></div>
          <div><dt>Минимальное покрытие</dt><dd>{minimumCoverage}</dd></div>
        </dl>
      </section>

      <section
        className={`${styles.draftSummarySection} ${styles.draftSummaryActions}`}
        aria-labelledby="profile-draft-save-title"
      >
        <h3 id="profile-draft-save-title">Черновик</h3>
        <Button
          icon={<Save />}
          fullWidth
          disabled={busy !== null || localErrors.length > 0}
          onClick={() => { void onSave(); }}
        >
          {busy === 'save' ? 'Сохраняем черновик…' : 'Сохранить черновик'}
        </Button>
        <Button
          variant="danger-ghost"
          fullWidth
          disabled={busy !== null}
          onClick={() => { void onAbandon(); }}
        >
          Отказаться от черновика
        </Button>
        {!canPublish && (
          <p className={styles.draftPermissionNote} role="note">
            У вас нет права на публикацию профиля. Черновик можно сохранить и проверить.
          </p>
        )}
      </section>

      <DraftValidationPanel draft={draft} localErrors={localErrors} />
    </>
  );
};

const PushProfileDraftView = ({
  projectId,
  draftId,
  resources,
  canEditProfile,
  canPublish,
  onSectionChange,
}: {
  projectId: string;
  draftId: string;
  resources: ReturnType<typeof usePushProfileDraftResources>;
  canEditProfile: boolean;
  canPublish: boolean;
  onSectionChange: (section: PushProfileDraftSection) => void;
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
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<DraftNotice | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const [navigationActionsTarget, setNavigationActionsTarget] = useState<HTMLElement | null>(null);
  const formDirty = useMemo(() => Boolean(
    form
    && draft
    && JSON.stringify(form) !== JSON.stringify(draft.form),
  ), [draft, form]);
  const formDirtyRef = useRef(formDirty);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);
  formDirtyRef.current = formDirty;

  useNavigationBlocker(async (request) => {
    if (!formDirtyRef.current) return true;
    const target = new URL(request.target, window.location.origin);
    const current = new URL(
      `${request.fromPathname}${request.fromSearch}`,
      window.location.origin,
    );
    if (target.pathname === current.pathname && target.search === current.search) {
      return true;
    }

    if (!leaveConfirmationRef.current) {
      leaveConfirmationRef.current = confirmAction({
        title: 'Покинуть страницу без сохранения?',
        message: 'Несохранённые изменения в профиле будут потеряны.',
        confirmLabel: 'Покинуть страницу',
        cancelLabel: 'Остаться в редакторе',
        tone: 'warning',
      }).finally(() => {
        leaveConfirmationRef.current = null;
      });
    }
    return leaveConfirmationRef.current;
  });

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
      scrollProfileDraftSection(panelId, behavior);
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

  useEffect(() => {
    if (!draft?.id) return undefined;
    const workspace = document.querySelector<HTMLElement>('[data-push-profile-v1-ui]');
    if (!workspace) return undefined;
    const rail = workspace.querySelector<HTMLElement>('aside[aria-label="Сводка профиля"]');
    let frame: number | null = null;

    const scheduleMainSectionUpdate = () => {
      if (frame !== null) return;
      frame = window.requestAnimationFrame(() => {
        frame = null;
        const railIsIndependent = Boolean(
          rail
          && (
            window.getComputedStyle(rail).position === 'sticky'
            || rail.scrollHeight > rail.clientHeight + 1
          ),
        );
        const sections = railIsIndependent
          ? PUSH_PROFILE_DRAFT_SECTIONS.filter(section => section.id !== 'publication')
          : PUSH_PROFILE_DRAFT_SECTIONS;
        const activationLine = workspace.getBoundingClientRect().top + 24;
        let activeSection = sections[0];
        sections.forEach((section) => {
          const panel = document.getElementById(section.panelId);
          if (panel && panel.getBoundingClientRect().top <= activationLine) {
            activeSection = section;
          }
        });
        if (
          workspace.scrollHeight > workspace.clientHeight
          && workspace.scrollTop + workspace.clientHeight >= workspace.scrollHeight - 8
        ) {
          activeSection = sections[sections.length - 1];
        }
        onSectionChange(activeSection.id);
      });
    };
    const handleRailScroll = () => onSectionChange('publication');

    workspace.addEventListener('scroll', scheduleMainSectionUpdate, { passive: true });
    rail?.addEventListener('scroll', handleRailScroll, { passive: true });
    return () => {
      workspace.removeEventListener('scroll', scheduleMainSectionUpdate);
      rail?.removeEventListener('scroll', handleRailScroll);
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [draft?.id, onSectionChange]);

  const update: FormUpdater = (updater) => {
    setForm((current) => {
      if (!current) return current;
      const next = updater(current);
      formDirtyRef.current = !draft
        || JSON.stringify(next) !== JSON.stringify(draft.form);
      return next;
    });
    setNotice(null);
  };

  const applyDraftEnvelope = (
    envelope: PushProfileEnvelope<PushProfileDraft>,
  ) => {
    setDraft(envelope.resource);
    setForm(envelope.resource.form);
    setEtag(envelope.etag);
    formDirtyRef.current = false;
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
    if (!etag) {
      throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
    }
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
      setNotice({
        intent: 'success',
        message: 'Загружена последняя версия черновика.',
      });
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const saveForm = () => run('save', async () => {
    await persistAll();
    setNotice({ intent: 'success', message: 'Черновик сохранён.' });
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
      ? { intent: 'success', message: 'Проверка пройдена. Профиль готов к публикации.' }
      : { intent: 'warning', message: 'Проверка завершена. Исправьте отмеченные настройки.' });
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
      setNotice({
        intent: 'warning',
        message: 'Профиль не опубликован: проверка нашла ошибки. Исправьте отмеченные настройки.',
      });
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
      title: 'Отказаться от черновика?',
      message: 'Черновик станет недоступен для редактирования. Опубликованные версии профиля не изменятся.',
      confirmLabel: 'Отказаться от черновика',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    });
    if (!confirmed) return;

    await run('abandon', async () => {
      if (!etag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      await abandonPushProfileDraft(
        projectId,
        draftId,
        etag,
        createPushProfileIdempotencyKey('abandon'),
      );
      await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
      formDirtyRef.current = false;
      navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
    });
  };

  if (resources.draft.isError && !resources.draft.data) {
    return <ProfileError error={resources.draft.error} onRetry={() => { void resources.draft.refetch(); }} />;
  }
  if (resources.draft.isLoading || !draft || !form || !etag) {
    return <ProfileLoading label="Загружаем черновик профиля…" />;
  }
  if (!canEditProfile) {
    return (
      <div className={styles.emptyState}>
        <Lock aria-hidden="true" />
        <h3>Редактирование недоступно</h3>
        <p>Для изменения черновика требуется право на редактирование профилей.</p>
        <Button
          as="a"
          href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
        >
          К списку профилей
        </Button>
      </div>
    );
  }

  const localValidation = pushProfileFormValidation(form);
  const localErrors = localValidation.errors;
  return (
    <div
      className={styles.draftView}
      data-push-profile-v1-draft={draft.id}
      data-push-profile-draft-layout="split"
    >
      {navigationActionsTarget && createPortal(
        <>
          <Button
            disabled={busy !== null || localErrors.length > 0}
            onClick={() => { void validate(); }}
          >
            {busy === 'validate' ? 'Проверяем черновик…' : 'Проверить черновик'}
          </Button>
          <Button
            appearance="primary"
            disabled={busy !== null || localErrors.length > 0 || !canPublish}
            onClick={() => { void publish(); }}
          >
            {busy === 'publish' ? 'Публикуем профиль…' : 'Опубликовать профиль'}
          </Button>
        </>,
        navigationActionsTarget,
      )}
      <PushQualityResizableRailLayout
        storageKey="push-quality-profile-editor-rail-width-v1"
        resizeAriaLabel="Изменить ширину сводки профиля"
        railAriaLabel="Сводка профиля"
        mainClassName={styles.draftMain}
        railClassName={styles.draftSummaryRail}
        main={(
          <>
            {error && (
              <PushFeedbackBanner
                intent="error"
                title={conflict ? 'Черновик уже изменён' : 'Операция не выполнена'}
              >
                <PushFeedbackBody>
                  {error}
                  {conflict && (
                    <>
                      <p>Несохранённые изменения в этой вкладке будут заменены.</p>
                      <Button size="small" disabled={busy !== null} onClick={() => { void reloadLatest(); }}>
                        Загрузить версию с сервера
                      </Button>
                    </>
                  )}
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}
            {notice && (
              <PushFeedbackBanner intent={notice.intent}>
                <PushFeedbackBody>{notice.message}</PushFeedbackBody>
              </PushFeedbackBanner>
            )}

            <ProfileIdentityPanel form={form} update={update} validation={localValidation} />
            <EvaluatorConfigurationPanel
              projectId={projectId}
              form={form}
              update={update}
              onContentReady={alignDeepLinkedSection}
              validationMessages={localValidation.fieldErrors.evaluators}
            />
            <ProfileFormulaPanel
              projectId={projectId}
              form={form}
              update={update}
              validationMessages={localValidation.fieldErrors.formula}
            />
          </>
        )}
        rail={(
          <ProfileDraftSummary
            draft={draft}
            form={form}
            formDirty={formDirty}
            localErrors={localErrors}
            busy={busy}
            canPublish={canPublish}
            onSave={saveForm}
            onAbandon={abandon}
          />
        )}
      />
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
      label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
      width: 'minmax(260px, 3fr)',
      sortable: false,
      visible: true,
      order: 0,
      render: (binding) => (
        <div className={styles.evaluatorNameCell}>
          <span>{binding.evaluator?.label ?? binding.evaluatorCode}</span>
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
        <PushText size={200}>
          {binding.evaluator?.familyCode ?? 'Не указана'}
        </PushText>
      ),
    },
    {
      key: 'evaluatorVersionId',
      label: 'Версия проверки',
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
      render: (item) => (
        <a
          className={styles.profileNameLink}
          href={pushProfileWithProject(
            `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
            projectId,
          )}
          onClick={(event) => event.stopPropagation()}
        >
          Версия {item.version}
        </a>
      ),
    },
    {
      key: 'availabilityStatus',
      label: 'Статус',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 1,
      render: (item) => (
        <div className={styles.badgeGroup}>
          <TableStatusBadge
            tone={tableStatusTone(item.availabilityStatus)}
            data-status={item.availabilityStatus}
            title={statusLabel(item.availabilityStatus)}
          >
            {statusLabel(item.availabilityStatus)}
          </TableStatusBadge>
          {item.defaultProfile && (
            <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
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
  const versionHref = (item: PushProfileVersion): string => pushProfileWithProject(
    `${PUSH_PROFILE_ROOT}/${encodeURIComponent(familyId)}/versions/${item.version}`,
    projectId,
  );

  return (
    <div className={styles.versionView} data-push-profile-v1-version={published.version}>
      <header className={styles.editorHeader}>
        <div>
          <span className={styles.eyebrow}>Сохранённая конфигурация · только чтение</span>
          <h2>{published.name}</h2>
          <p>Версия {published.version} · опубликована {formatDate(published.publishedAt)} пользователем {published.publishedBy}</p>
        </div>
        <div className={styles.familyHeader}>
          <PushStatusBadge tone={statusTone(published.availabilityStatus)}>
            {statusLabel(published.availabilityStatus)}
          </PushStatusBadge>
          {published.defaultProfile && (
            <PushStatusBadge tone="brand">По умолчанию</PushStatusBadge>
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
                as="a"
                href={versionHref(item)}
                size="small"
                appearance="subtle"
                icon={<History />}
                aria-label={`Открыть версию ${item.version}`}
                title={`Открыть версию ${item.version}`}
                onClick={(event) => event.stopPropagation()}
              />
            )}
            emptyMessage="История версий пока пуста."
          />
        </section>
        <main className={styles.versionContent}>
          <section className={styles.panel}>
            <div className={styles.panelHeading}>
              <div><span>1</span><h3>Профиль</h3></div>
              <p>Название и описание сохранённой версии профиля.</p>
            </div>
            <dl className={styles.compactFacts}>
              <div><dt>Название</dt><dd>{detail.form.name}</dd></div>
              <div><dt>Описание</dt><dd>{detail.form.description || 'Не задано'}</dd></div>
            </dl>
          </section>
          <section className={styles.panel}>
            <div className={styles.panelHeading}>
              <div><span>2</span><h3>Проверки и версии</h3></div>
              <p>Профиль запускает каждую выбранную проверку отдельно по сохранённой версии.</p>
            </div>
            {evaluators.isError && (
              <PushFeedbackBanner intent="warning">
                <PushFeedbackBody>
                  Названия части проверок временно недоступны. Точные коды и версии сохранены ниже без потери данных.
                </PushFeedbackBody>
              </PushFeedbackBanner>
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
                <h4>Сохранённый расчёт оценки</h4>
                <dl className={styles.compactFacts}>
                  <div>
                    <dt>Способ расчёта</dt>
                    <dd>Двухуровневое средневзвешенное</dd>
                  </div>
                  <div>
                    <dt>Минимальное покрытие</dt>
                    <dd>{(detail.form.scoreFormula.minimumCoverage * 100).toFixed(0)}%</dd>
                  </div>
                  <div>
                    <dt>Неполные данные</dt>
                    <dd>{missingResultPolicyLabel(detail.form.scoreFormula.missingResultPolicy)}</dd>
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
                  <summary>Технические данные расчёта</summary>
                  <pre>{JSON.stringify(detail.form.scoreFormula, null, 2)}</pre>
                </details>
              </div>
            ) : (
              <PushText size={200} className={styles.muted}>
                В этой версии все проверки имеют одинаковый вес.
              </PushText>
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
                <PushField label="Код причины вывода">
                  <PushInput
                    value={retirementReason}
                    disabled={published.availabilityStatus !== 'PUBLISHED'}
                    onChange={(_, data) => setRetirementReason(data.value.toUpperCase().replace(/[^A-Z0-9_]/g, ''))}
                  />
                </PushField>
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
  const { navigate, replace, pathname, search } = useRouter();
  const queryClient = useQueryClient();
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
  const creatingProfileRef = useRef(false);
  const [profileCreationBusy, setProfileCreationBusy] = useState(false);
  const [profileCreationError, setProfileCreationError] = useState<string | null>(null);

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
    if (!isCreate) return;
    replace(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
  }, [isCreate, projectId, replace]);

  useEffect(() => {
    setProfileCreationError(null);
  }, [projectId]);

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
      scrollProfileDraftSection(item.panelId, 'smooth');
    });
  };

  const onProjectChange = (nextProjectId: string) => {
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
  const createRecommendedProfile = useCallback(async () => {
    if (creatingProfileRef.current || !projectId || !canEditProfile) return;
    creatingProfileRef.current = true;
    setProfileCreationBusy(true);
    setProfileCreationError(null);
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
      await queryClient.invalidateQueries({
        queryKey: pushProfileKeys.families(projectId),
      });
      navigate(pushProfileWithProject(
        `${PUSH_PROFILE_ROOT}/drafts/${encodeURIComponent(envelope.resource.id)}`,
        projectId,
      ));
    } catch (caught) {
      setProfileCreationError(pushProfileErrorMessage(caught));
    } finally {
      creatingProfileRef.current = false;
      setProfileCreationBusy(false);
    }
  }, [canEditProfile, navigate, projectId, queryClient]);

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
        kind: 'anchors',
        ariaLabel: 'Разделы черновика профиля',
        selectedValue: draftSection,
        items: [...PUSH_PROFILE_DRAFT_SECTIONS],
        onSelect: selectDraftSection,
      } : undefined}
      navigationActions={isCatalog && canEditProfile ? (
          <Button
            appearance="primary"
            icon={profileCreationBusy ? <PushSpinner size="tiny" /> : <Plus />}
            disabled={profileCreationBusy || !projectId}
            aria-busy={profileCreationBusy}
            onClick={() => { void createRecommendedProfile(); }}
          >
            {profileCreationBusy ? 'Создаём…' : 'Создать профиль'}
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
            as="a"
            href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
            appearance="subtle"
            icon={<ArrowLeft />}
          >
            К профилям
          </Button>
        ) : undefined}
      contentClassName={styles.shellContent}
    >
      <div
        className={`${styles.workspace} ${isCatalog ? styles.workspaceCatalog : ''} ${
          draftMatch ? styles.workspaceDraft : ''
        }`}
        data-push-profile-v1-ui="api-backed-v1"
        data-push-quality-scroll-container="true"
      >
        {isCatalog && profileCreationError && (
          <PushFeedbackBanner intent="error" title="Не удалось создать профиль">
            <PushFeedbackBody>
              {profileCreationError} Повторите попытку.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {cachedFoundationError && (
          <PushFeedbackBanner intent="warning">
            <PushFeedbackBody>
              Показаны ранее загруженные данные профилей. Обновление временно недоступно.
            </PushFeedbackBody>
          </PushFeedbackBanner>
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
          <ProfileLoading label="Возвращаем к списку профилей…" />
        ) : draftMatch ? (
          <PushProfileDraftView
            projectId={projectId}
            draftId={currentDraftId}
            resources={draftResources}
            canEditProfile={canEditProfile}
            canPublish={canPublish}
            onSectionChange={setDraftSection}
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
            <Button
              as="a"
              href={pushProfileWithProject(PUSH_PROFILE_ROOT, projectId)}
            >
              К профилям
            </Button>
          </div>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushProfileWorkspace;
