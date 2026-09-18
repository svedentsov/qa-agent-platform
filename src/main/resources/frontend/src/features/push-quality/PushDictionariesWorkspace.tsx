import {
  PushButton,
  PushFeedbackBanner,
  PushField,
  PushInput,
  PushPageState,
  PushSpinner,
  PushStatusBadge,
  PushText,
  PushTextarea,
} from './PushQualityPlatformUi';
import { DetailsDrawer } from '../../components';
import {
  ExternalLink,
  Pencil,
  Plus,
  Save,
  Trash2,
} from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  DATE_TIME_COLUMN_WIDTH,
  DataTable,
  DateCell,
  TitleCell,
  type ColumnDef,
  type SortState,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '../../components/confirmation/confirmAction';
import { SearchInput } from '../../components/table-toolbar';
import { useNavigationBlocker, useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  createPushProfileIdempotencyKey,
  createPushProjectDictionaryDraft,
  deletePushProjectDictionaryDraft,
  publishPushProjectDictionaryDraft,
  updatePushProjectDictionaryDraft,
  type PushProjectDictionaryType,
  type PushProjectDictionaryEntry,
  type PushProjectDictionaryEvaluatorUsage,
  type PushProjectDictionaryState,
} from './pushProfileApi';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PushDataTable } from './PushDataTable';
import { pushErrorText } from './pushQualityLabels';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import {
  usePushProfileFoundation,
  usePushProjectDictionaryResources,
} from './usePushProfileResources';
import styles from './PushDictionariesWorkspace.module.css';

type DictionaryDefinition = {
  type: PushProjectDictionaryType;
  label: string;
  description: string;
  editor: PushProjectDictionaryState['editor'] | null;
  state: PushProjectDictionaryState | null;
  entryCount: number;
  draftRevision: number | null;
  publishedVersion: number | null;
  createdAt: string | null;
  updatedAt: string | null;
};

type EntryField = 'term' | 'value' | 'note';
type EntryValidation = Partial<Record<EntryField, string>>;
type BusyAction = 'create' | 'save' | 'publish' | 'delete' | null;

const MAX_ENTRIES = 2_000;
const MAX_DISPLAY_NAME_LENGTH = 160;
const MAX_DESCRIPTION_LENGTH = 1_000;
const MAX_TERM_LENGTH = 160;
const MAX_VALUE_LENGTH = 500;
const CONTROL_CHARACTER = /[\u0000-\u001F\u007F]/u;
const DEFAULT_DICTIONARY_SORT_STATE: SortState = {
  field: 'label',
  desc: false,
};

const PROJECT_DICTIONARY_TYPES = [
  'COUNTRY_POLICY',
  'HOLIDAY_POLICY',
  'LEGAL_REFERENCE',
  'EMOJI_COMPATIBILITY_POLICY',
  'PRODUCT_CATALOG',
  'EDITORIAL_LEXICON',
  'PAIN_WORD_LIST',
  'BRAND_DICTIONARY',
  'WORD_REPLACEMENTS',
  'EXCEPTIONS',
  'EMOJI_ALLOWLIST',
] as const satisfies readonly PushProjectDictionaryType[];

const newEntry = (): PushProjectDictionaryEntry => ({
  entryId: globalThis.crypto?.randomUUID?.() ?? `entry-${Date.now()}-${Math.random()}`,
  term: '',
  value: null,
  note: null,
});

const capabilityAllowed = (
  operations: Array<{ code: string; allowed: boolean }> | undefined,
  code: string,
) => operations?.some(operation => operation.code === code && operation.allowed) ?? false;

const dictionaryHref = (
  projectId: string,
  type?: PushProjectDictionaryType,
): string => {
  const params = new URLSearchParams();
  if (projectId) params.set('projectId', projectId);
  if (type) params.set('dictionary', type);
  const query = params.toString();
  return `/ai-agent-testing/push-quality/dictionaries${query ? `?${query}` : ''}`;
};

const evaluatorHref = (
  projectId: string,
  usage: PushProjectDictionaryEvaluatorUsage,
): string => {
  const params = new URLSearchParams({
    projectId,
    peek: usage.evaluatorCode,
    evaluatorVersionId: usage.versionId,
  });
  return `/ai-agent-testing/push-quality/evaluators?${params}`;
};

const entriesEqual = (
  current: PushProjectDictionaryEntry[],
  persisted: PushProjectDictionaryEntry[],
): boolean => current.length === persisted.length && current.every((entry, index) => {
  const saved = persisted[index];
  return entry.entryId === saved?.entryId
    && entry.term === saved.term
    && (entry.value ?? null) === (saved.value ?? null)
    && (entry.note ?? null) === (saved.note ?? null);
});

const optionalTrimmed = (value: string | null | undefined): string | null => {
  const trimmed = value?.trim() ?? '';
  return trimmed || null;
};

const entriesForMutation = (
  entries: PushProjectDictionaryEntry[],
  editor: PushProjectDictionaryState['editor'] | null,
): PushProjectDictionaryEntry[] => entries.map(entry => ({
  ...entry,
  term: entry.term.trim(),
  value: editor === 'TWO_COLUMN_TABLE' ? optionalTrimmed(entry.value) : null,
  note: optionalTrimmed(entry.note),
}));

const validateEntries = (
  entries: PushProjectDictionaryEntry[],
  editor: PushProjectDictionaryState['editor'] | null,
) => {
  const byEntryId = new Map<string, EntryValidation>();
  const termEntries = new Map<string, string[]>();

  const addError = (
    entryId: string,
    field: EntryField,
    message: string,
  ) => {
    const validation = { ...(byEntryId.get(entryId) ?? {}) };
    if (!validation[field]) validation[field] = message;
    byEntryId.set(entryId, validation);
  };

  entries.forEach((entry) => {
    const term = entry.term.trim();
    const value = entry.value?.trim() ?? '';

    if (!term) {
      addError(entry.entryId, 'term', 'Укажите значение.');
    } else {
      if (entry.term.length > MAX_TERM_LENGTH) {
        addError(entry.entryId, 'term', `Не более ${MAX_TERM_LENGTH} символов.`);
      }
      const normalizedTerm = term.toLowerCase();
      termEntries.set(normalizedTerm, [
        ...(termEntries.get(normalizedTerm) ?? []),
        entry.entryId,
      ]);
    }

    if (editor === 'TWO_COLUMN_TABLE' && !value) {
      addError(entry.entryId, 'value', 'Укажите замену.');
    } else if ((entry.value?.length ?? 0) > MAX_VALUE_LENGTH) {
      addError(entry.entryId, 'value', `Не более ${MAX_VALUE_LENGTH} символов.`);
    }

    if (entry.note && entry.note.length > MAX_VALUE_LENGTH) {
      addError(entry.entryId, 'note', `Не более ${MAX_VALUE_LENGTH} символов.`);
    }
  });

  termEntries.forEach((entryIds) => {
    if (entryIds.length < 2) return;
    entryIds.forEach(entryId => addError(
      entryId,
      'term',
      'Такое значение уже есть в справочнике.',
    ));
  });

  const exceedsLimit = entries.length > MAX_ENTRIES;
  return {
    byEntryId,
    exceedsLimit,
    hasErrors: exceedsLimit || byEntryId.size > 0,
  };
};

export const PushDictionariesWorkspace: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const projectId = useMemo(() => (
    new URLSearchParams(search).get('projectId') ?? storedProjectId ?? ''
  ), [search, storedProjectId]);
  const requestedDictionary = useMemo(() => (
    new URLSearchParams(search).get('dictionary') as PushProjectDictionaryType | null
  ), [search]);
  const selectedType = requestedDictionary
    && PROJECT_DICTIONARY_TYPES.includes(requestedDictionary)
    ? requestedDictionary
    : null;
  const selectedVersionTypes = useMemo<PushProjectDictionaryType[]>(
    () => selectedType ? [selectedType] : [],
    [selectedType],
  );
  const foundation = usePushProfileFoundation(projectId);
  const resources = usePushProjectDictionaryResources(
    projectId,
    selectedVersionTypes,
    true,
  );
  const selectedVersions = resources.versions[0];
  const [query, setQuery] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [dictionaryDescription, setDictionaryDescription] = useState('');
  const [entries, setEntries] = useState<PushProjectDictionaryEntry[]>([]);
  const [busyAction, setBusyAction] = useState<BusyAction>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const drawerContentRef = useRef<HTMLDivElement>(null);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);
  const skipNextNavigationBlockerRef = useRef(false);
  const busy = busyAction !== null;

  const allRows = useMemo<DictionaryDefinition[]>(() => (
    PROJECT_DICTIONARY_TYPES.map((type) => {
      const state = resources.state.data?.find(item => item.type === type) ?? null;
      const metadata = state?.draft ?? state?.latestPublished;
      return {
        type,
        label: metadata?.displayName ?? type,
        description: metadata?.description ?? 'Название и описание ещё не настроены.',
        editor: state?.editor ?? null,
        state,
        entryCount: state?.draft?.entries.length
          ?? state?.latestPublished?.entries.length
          ?? 0,
        draftRevision: state?.draft?.revision ?? null,
        publishedVersion: state?.latestPublished?.version ?? null,
        createdAt: state?.draft?.createdAt
          ?? state?.latestPublished?.publishedAt
          ?? null,
        updatedAt: state?.draft?.updatedAt
          ?? state?.latestPublished?.publishedAt
          ?? null,
      };
    })
  ), [resources.state.data]);

  const rows = useMemo(() => {
    const normalized = query.trim().toLocaleLowerCase('ru-RU');
    if (!normalized) return allRows;
    return allRows.filter(row => (
      row.label.toLocaleLowerCase('ru-RU').includes(normalized)
      || row.description.toLocaleLowerCase('ru-RU').includes(normalized)
      || row.type.toLocaleLowerCase('ru-RU').includes(normalized)
    ));
  }, [allRows, query]);

  const selected = allRows.find(row => row.type === selectedType) ?? null;

  useEffect(() => {
    if (!selected) {
      setDisplayName('');
      setDictionaryDescription('');
      setEntries([]);
      return;
    }
    const metadata = selected.state?.draft ?? selected.state?.latestPublished;
    setDisplayName(metadata?.displayName ?? '');
    setDictionaryDescription(metadata?.description ?? '');
    setEntries((selected.state?.draft?.entries
      ?? selected.state?.latestPublished?.entries
      ?? []).map(entry => ({ ...entry })));
    setError('');
    setNotice('');
  }, [
    selected?.state?.draft?.id,
    selected?.state?.draft?.revision,
    selected?.state?.latestPublished?.id,
    selected?.state?.latestPublished?.version,
    selectedType,
  ]);

  useEffect(() => {
    const drawerBody = drawerContentRef.current?.closest('[data-details-drawer-body]');
    if (drawerBody instanceof HTMLElement) drawerBody.scrollTop = 0;
  }, [selectedType]);

  const canEditDictionaries = capabilityAllowed(
    foundation.capabilities.data?.operations,
    'EDIT_PROJECT_DICTIONARIES',
  );
  const canEdit = canEditDictionaries && Boolean(selected?.editor);
  const editableDraft = Boolean(selected?.state?.draft && canEdit);
  const metadataValidation = useMemo(() => ({
    displayName: !displayName.trim()
      ? 'Укажите название.'
      : displayName.length > MAX_DISPLAY_NAME_LENGTH
        ? `Не более ${MAX_DISPLAY_NAME_LENGTH} символов.`
        : CONTROL_CHARACTER.test(displayName)
          ? 'Используйте одну строку без управляющих символов.'
        : '',
    description: !dictionaryDescription.trim()
      ? 'Укажите описание.'
      : dictionaryDescription.length > MAX_DESCRIPTION_LENGTH
        ? `Не более ${MAX_DESCRIPTION_LENGTH} символов.`
        : CONTROL_CHARACTER.test(dictionaryDescription)
          ? 'Используйте один абзац без переносов строк.'
        : '',
  }), [dictionaryDescription, displayName]);
  const validation = useMemo(
    () => validateEntries(entries, selected?.editor ?? null),
    [entries, selected?.editor],
  );
  const persistedDictionary = selected?.state?.draft ?? selected?.state?.latestPublished;
  const isDirty = Boolean(selected) && (
    displayName !== (persistedDictionary?.displayName ?? '')
    || dictionaryDescription !== (persistedDictionary?.description ?? '')
    || (Boolean(selected?.state?.draft) && !entriesEqual(
      entries,
      selected?.state?.draft?.entries ?? [],
    ))
  );

  useEffect(() => {
    if (!isDirty) return undefined;
    const warnBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', warnBeforeUnload);
    return () => window.removeEventListener('beforeunload', warnBeforeUnload);
  }, [isDirty]);

  const confirmEditorLeave = useCallback(async (): Promise<boolean> => {
    if (!isDirty) return true;
    if (!leaveConfirmationRef.current) {
      leaveConfirmationRef.current = confirmAction({
        title: 'Перейти без сохранения?',
        message: 'В справочнике есть несохранённые изменения. Если продолжить, они будут потеряны.',
        confirmLabel: 'Продолжить без сохранения',
        cancelLabel: 'Остаться в редакторе',
        tone: 'warning',
      }).finally(() => {
        leaveConfirmationRef.current = null;
      });
    }
    return leaveConfirmationRef.current;
  }, [isDirty]);

  const navigationBlocker = useCallback((): Promise<boolean> | boolean => {
    if (skipNextNavigationBlockerRef.current) {
      skipNextNavigationBlockerRef.current = false;
      return true;
    }
    return confirmEditorLeave();
  }, [confirmEditorLeave]);

  useNavigationBlocker(navigationBlocker, isDirty);

  const invalidate = async (type: PushProjectDictionaryType) => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: pushProfileKeys.dictionaries(projectId) }),
      queryClient.invalidateQueries({ queryKey: pushProfileKeys.dictionaryVersions(projectId, type) }),
    ]);
  };

  const createDraft = async () => {
    if (!selected || busy || !canEdit) return;
    setBusyAction('create');
    setError('');
    setNotice('');
    try {
      await createPushProjectDictionaryDraft(
        projectId,
        selected.type,
        selected.state?.latestPublished?.id ?? null,
        displayName.trim(),
        dictionaryDescription.trim(),
        entriesForMutation(entries, selected.editor),
        createPushProfileIdempotencyKey(`dictionary-${selected.type.toLowerCase()}-create`),
      );
      await invalidate(selected.type);
      setNotice('Черновик справочника создан.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось создать черновик справочника.'));
    } finally {
      setBusyAction(null);
    }
  };

  const saveDraft = async () => {
    const draft = selected?.state?.draft;
    if (
      !selected || !draft || busy || !canEdit || validation.hasErrors
      || metadataValidation.displayName || metadataValidation.description
    ) return null;
    setBusyAction('save');
    setError('');
    setNotice('');
    try {
      const saved = await updatePushProjectDictionaryDraft(
        projectId,
        draft.id,
        `"push-project-dictionary-draft-${draft.revision}"`,
        displayName.trim(),
        dictionaryDescription.trim(),
        entriesForMutation(entries, selected.editor),
      );
      await invalidate(selected.type);
      setNotice('Изменения справочника сохранены.');
      return saved;
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось сохранить справочник.'));
      return null;
    } finally {
      setBusyAction(null);
    }
  };

  const publishDraft = async () => {
    const draft = selected?.state?.draft;
    if (
      !selected
      || !draft
      || busy
      || !canEdit
      || entries.length === 0
      || validation.hasErrors
      || metadataValidation.displayName
      || metadataValidation.description
    ) return;
    setBusyAction('publish');
    setError('');
    setNotice('');
    try {
      const saved = await updatePushProjectDictionaryDraft(
        projectId,
        draft.id,
        `"push-project-dictionary-draft-${draft.revision}"`,
        displayName.trim(),
        dictionaryDescription.trim(),
        entriesForMutation(entries, selected.editor),
      );
      await publishPushProjectDictionaryDraft(
        projectId,
        draft.id,
        saved.etag,
        createPushProfileIdempotencyKey(`dictionary-${selected.type.toLowerCase()}-publish`),
      );
      await invalidate(selected.type);
      setNotice('Новая версия справочника опубликована.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось опубликовать справочник.'));
    } finally {
      setBusyAction(null);
    }
  };

  const deleteDraft = async (row: DictionaryDefinition) => {
    const draft = row.state?.draft;
    if (!draft || busy || !canEditDictionaries) return;
    const confirmed = await confirmAction({
      title: 'Удалить черновик справочника?',
      message: `Черновик «${row.label}» будет удалён. Опубликованные версии останутся без изменений.`,
      confirmLabel: 'Удалить черновик',
      cancelLabel: 'Отмена',
      tone: 'danger',
    });
    if (!confirmed) return;
    if (row.type !== selectedType) {
      navigate(dictionaryHref(projectId, row.type));
    }
    setBusyAction('delete');
    setError('');
    setNotice('');
    try {
      await deletePushProjectDictionaryDraft(
        projectId,
        draft.id,
        `"push-project-dictionary-draft-${draft.revision}"`,
      );
      await invalidate(row.type);
      setNotice('Черновик справочника удалён. Опубликованные версии сохранены.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось удалить черновик справочника.'));
    } finally {
      setBusyAction(null);
    }
  };

  const getDictionaryContextMenuItems = (
    row: DictionaryDefinition,
  ): ContextMenuItem[] => [{
    key: 'open',
    label: 'Открыть',
    icon: <ExternalLink size={16} />,
    onClick: () => navigate(dictionaryHref(projectId, row.type)),
  }, {
    key: row.state?.draft ? 'edit' : 'create',
    label: row.state?.draft ? 'Редактировать' : 'Создать черновик',
    icon: row.state?.draft ? <Pencil size={16} /> : <Plus size={16} />,
    onClick: () => navigate(dictionaryHref(projectId, row.type)),
    disabled: !row.editor || !canEditDictionaries || busy,
  }, {
    key: 'delete',
    label: 'Удалить черновик',
    icon: <Trash2 size={16} />,
    onClick: () => { void deleteDraft(row); },
    variant: 'danger',
    disabled: !row.state?.draft || !canEditDictionaries || busy,
  }];

  const retryLoading = () => {
    void Promise.all([
      foundation.catalog.refetch(),
      foundation.capabilities.refetch(),
      resources.state.refetch(),
      ...(selectedVersions ? [selectedVersions.refetch()] : []),
    ]);
  };

  const columns = useMemo<ColumnDef<DictionaryDefinition>[]>(() => ([
    {
      key: 'label', label: 'Справочник', width: 'minmax(260px, max-content)',
      stretch: false, sortable: true,
      visible: true, order: 1,
      render: row => row.label,
    },
    {
      key: 'type', label: 'Код', width: 'minmax(210px, max-content)',
      stretch: false, sortable: true,
      visible: true, order: 2,
      render: row => <code>{row.type}</code>,
    },
    {
      key: 'editor', label: 'Структура', width: '160px', stretch: false, sortable: true,
      visible: true, order: 3,
      render: row => row.editor === 'TWO_COLUMN_TABLE'
        ? 'Термин и замена'
        : row.editor === 'CHIPS' ? 'Список значений' : '—',
    },
    {
      key: 'entryCount', label: 'Записей', width: '100px', stretch: false, sortable: true,
      visible: true, order: 4,
      render: row => row.entryCount,
    },
    {
      key: 'draftRevision', label: 'Черновик', width: '130px', stretch: false, sortable: true,
      visible: true, order: 5,
      render: row => row.draftRevision != null
        ? <PushStatusBadge tone="warning">Редакция {row.draftRevision}</PushStatusBadge>
        : '—',
    },
    {
      key: 'publishedVersion', label: 'Опубликовано', width: '140px', stretch: false, sortable: true,
      visible: true, order: 6,
      render: row => row.publishedVersion != null
        ? <PushStatusBadge tone="success">Версия {row.publishedVersion}</PushStatusBadge>
        : 'Нет версии',
    },
    {
      key: 'createdAt', label: 'Создано', width: DATE_TIME_COLUMN_WIDTH,
      stretch: false, sortable: true,
      visible: true, order: 7,
      render: row => <DateCell date={row.createdAt} includeTime />,
    },
    {
      key: 'updatedAt', label: 'Обновлено', width: DATE_TIME_COLUMN_WIDTH,
      stretch: false, sortable: true,
      visible: true, order: 8,
      render: row => <DateCell date={row.updatedAt} includeTime />,
    },
    {
      key: 'actions', label: 'Действия', width: '96px', stretch: false, sortable: false,
      visible: true, order: 9, align: 'center',
    },
  ]), []);

  const evaluatorUsageColumns = useMemo<ColumnDef<PushProjectDictionaryEvaluatorUsage>[]>(
    () => ([
      {
        key: 'evaluatorLabel',
        label: 'Проверка',
        width: 'minmax(260px, 2fr)',
        sortable: true,
        visible: true,
        order: 1,
        sortValue: usage => usage.evaluatorLabel,
        render: usage => (
          <TitleCell
            title={usage.evaluatorLabel}
            href={evaluatorHref(projectId, usage)}
            target="_blank"
            rel="noopener noreferrer"
          />
        ),
      },
      {
        key: 'evaluatorCode',
        label: 'Код',
        width: 'minmax(220px, 1.3fr)',
        sortable: true,
        visible: true,
        order: 2,
        sortValue: usage => usage.evaluatorCode,
        render: usage => <code>{usage.evaluatorCode}</code>,
      },
      {
        key: 'version',
        label: 'Версия',
        width: '220px',
        sortable: true,
        visible: true,
        order: 3,
        sortValue: usage => usage.version,
        render: usage => (
          <span>
            v{usage.version}
            {usage.current && ' · текущая'}
            {usage.production && ' · рабочая версия'}
          </span>
        ),
      },
    ]),
    [projectId],
  );

  const loading = foundation.catalog.isLoading
    || foundation.capabilities.isLoading
    || resources.state.isLoading;
  const loadingFailed = foundation.catalog.isError
    || foundation.capabilities.isError
    || resources.state.isError;
  const loadingError = foundation.catalog.error
    ?? foundation.capabilities.error
    ?? resources.state.error;
  const selectedDraft = selected?.state?.draft;
  const selectedPublished = selected?.state?.latestPublished;
  const selectedEvaluatorUsages = selected?.state?.evaluatorUsages ?? [];

  const changeProject = (nextProjectId: string) => {
    if (nextProjectId === projectId) return;
    void confirmEditorLeave().then((canLeave) => {
      if (!canLeave) return;
      setStoredProjectId(nextProjectId || null);
      if (isDirty) skipNextNavigationBlockerRef.current = true;
      navigate(dictionaryHref(nextProjectId));
    });
  };

  return (
    <PushQualitySectionShell
      activeSection="dictionaries"
      title="Справочники"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.workspace}>
        {!projectId ? (
          <PushPageState
            className={styles.pageState}
            kind="empty"
            title="Выберите проект"
            description="После выбора проекта здесь появятся его справочники."
          />
        ) : loading ? (
          <PushPageState className={styles.pageState} kind="loading" title="Загружаем справочники…" />
        ) : loadingFailed ? (
          <PushPageState
            className={styles.pageState}
            kind="error"
            title="Не удалось загрузить справочники"
            description={pushErrorText(loadingError, 'Проверьте соединение и повторите попытку.')}
            actionLabel="Повторить"
            onAction={retryLoading}
          />
        ) : (
          <PushDataTable<DictionaryDefinition>
            ariaLabel="Справочники проекта"
            tableId="push-project-dictionaries-v2"
            className={styles.dictionaryTable}
            data={rows}
            defaultSortState={DEFAULT_DICTIONARY_SORT_STATE}
            defaultColumns={columns}
            configurable={false}
            pagination={{ initialPageSize: 100 }}
            getItemId={row => row.type}
            getRowLabel={row => row.label}
            onRowClick={(row) => {
              if (row.type === selectedType) return;
              navigate(dictionaryHref(projectId, row.type));
            }}
            getAdditionalContextMenuItems={getDictionaryContextMenuItems}
            renderActions={(row) => (
              <div className={styles.rowActions}>
                <PushButton
                  size="small"
                  appearance="subtle"
                  icon={row.state?.draft ? <Pencil /> : <Plus />}
                  aria-label={row.state?.draft
                    ? `Редактировать ${row.label}`
                    : `Создать черновик ${row.label}`}
                  title={row.state?.draft ? 'Редактировать' : 'Создать черновик'}
                  disabled={busy || !row.editor || !canEditDictionaries}
                  onClick={(event) => {
                    event.stopPropagation();
                    navigate(dictionaryHref(projectId, row.type));
                  }}
                />
                {row.state?.draft && (
                  <PushButton
                    size="small"
                    variant="danger-ghost"
                    icon={<Trash2 />}
                    aria-label={`Удалить черновик ${row.label}`}
                    title="Удалить черновик"
                    disabled={busy || !canEditDictionaries}
                    onClick={(event) => {
                      event.stopPropagation();
                      void deleteDraft(row);
                    }}
                  />
                )}
              </div>
            )}
            detailingIds={selectedType ? new Set([selectedType]) : undefined}
            renderEmptyState={() => (
              <PushPageState
                kind="no-results"
                variant="compact"
                title="Справочники не найдены"
                description="Измените запрос или сбросьте поиск."
                actionLabel="Сбросить поиск"
                onAction={() => setQuery('')}
              />
            )}
            toolbar={{
              className: styles.dictionaryToolbar,
              left: (
                <SearchInput
                  className={styles.dictionarySearch}
                  aria-label="Поиск справочников"
                  value={query}
                  onChange={setQuery}
                  placeholder="Название или код…"
                />
              ),
            }}
          />
        )}
      </div>

      <DetailsDrawer
        open={Boolean(selected)}
        onOpenChange={(open) => {
          if (!open) navigate(dictionaryHref(projectId));
        }}
        title={selected?.label ?? 'Настройка справочника'}
        ariaLabel={selected?.label ?? 'Настройка справочника'}
        size="large"
        modalType="non-modal"
        variant="peek"
        actions={selected && canEdit ? (
          selectedDraft ? (
            <>
              <PushButton
                variant="danger-ghost"
                icon={busyAction === 'delete'
                  ? <PushSpinner size="tiny" aria-label="Удаление черновика" />
                  : <Trash2 />}
                disabled={busy}
                onClick={() => { void deleteDraft(selected); }}
              >
                {busyAction === 'delete' ? 'Удаляем…' : 'Удалить черновик'}
              </PushButton>
              <PushButton
                appearance="secondary"
                icon={busyAction === 'save'
                  ? <PushSpinner size="tiny" aria-label="Сохранение справочника" />
                  : <Save />}
                disabled={
                  busy
                  || !isDirty
                  || validation.hasErrors
                  || Boolean(metadataValidation.displayName)
                  || Boolean(metadataValidation.description)
                }
                title={!isDirty ? 'Нет несохранённых изменений' : undefined}
                onClick={() => { void saveDraft(); }}
              >
                {busyAction === 'save' ? 'Сохраняем…' : 'Сохранить'}
              </PushButton>
              <PushButton
                appearance="primary"
                icon={busyAction === 'publish'
                  ? <PushSpinner size="tiny" aria-label="Публикация справочника" />
                  : undefined}
                disabled={
                  busy
                  || entries.length === 0
                  || validation.hasErrors
                  || Boolean(metadataValidation.displayName)
                  || Boolean(metadataValidation.description)
                }
                onClick={() => { void publishDraft(); }}
              >
                {busyAction === 'publish' ? 'Публикуем…' : 'Опубликовать версию'}
              </PushButton>
            </>
          ) : (
            <PushButton
              appearance="primary"
              icon={busyAction === 'create'
                ? <PushSpinner size="tiny" aria-label="Создание черновика" />
                : <Plus />}
              disabled={
                busy
                || Boolean(metadataValidation.displayName)
                || Boolean(metadataValidation.description)
              }
              onClick={() => { void createDraft(); }}
            >
              {busyAction === 'create' ? 'Создаём…' : 'Создать черновик'}
            </PushButton>
          )
        ) : undefined}
      >
        {selected && (
          <div
            ref={drawerContentRef}
            className={styles.drawerContent}
            aria-busy={busy || undefined}
          >
            <section className={styles.summary}>
              <div className={styles.summaryLead}>
                <div className={styles.summaryStatuses}>
                  {selectedDraft ? (
                    <PushStatusBadge tone="warning">
                      Черновик · редакция {selectedDraft.revision}
                    </PushStatusBadge>
                  ) : selectedPublished ? (
                    <PushStatusBadge tone="success">
                      Опубликовано · версия {selectedPublished.version}
                    </PushStatusBadge>
                  ) : (
                    <PushStatusBadge tone="neutral">Не опубликовано</PushStatusBadge>
                  )}
                  {isDirty && <PushStatusBadge tone="warning">Не сохранено</PushStatusBadge>}
                </div>
              </div>
              <dl>
                <div><dt>Код</dt><dd><code>{selected.type}</code></dd></div>
                <div><dt>Структура</dt><dd>{selected.editor === 'TWO_COLUMN_TABLE'
                  ? 'Термин и замена'
                  : selected.editor === 'CHIPS' ? 'Список значений' : '—'}</dd></div>
                <div><dt>Последняя опубликованная версия</dt><dd>{selectedPublished?.version ?? 'Нет'}</dd></div>
                <div><dt>Всего версий</dt><dd>{selectedVersions?.isLoading
                  ? 'Загрузка…'
                  : selectedVersions?.isError ? 'Недоступно' : selectedVersions?.data?.length ?? 0}</dd></div>
              </dl>
            </section>

            <section
              className={styles.metadataSection}
              aria-labelledby="push-dictionary-metadata-heading"
            >
              <div className={styles.metadataHeading}>
                <PushText
                  id="push-dictionary-metadata-heading"
                  as="h3"
                  size={500}
                  weight="semibold"
                >
                  Название и описание
                </PushText>
                <PushText size={200}>
                  Эти данные публикуются вместе со значениями и подставляются
                  в инструкцию проверки без жёстких названий из кода.
                </PushText>
              </div>
              <div className={styles.metadataFields}>
                <PushField
                  label="Название"
                  required
                  validationMessage={metadataValidation.displayName}
                  validationState={metadataValidation.displayName ? 'error' : 'none'}
                >
                  <PushInput
                    value={displayName}
                    maxLength={MAX_DISPLAY_NAME_LENGTH}
                    disabled={!canEdit || busy}
                    aria-invalid={Boolean(metadataValidation.displayName)}
                    onChange={(_, data) => setDisplayName(data.value)}
                  />
                </PushField>
                <PushField
                  label="Описание"
                  required
                  validationMessage={metadataValidation.description}
                  validationState={metadataValidation.description ? 'error' : 'none'}
                >
                  <PushTextarea
                    value={dictionaryDescription}
                    maxLength={MAX_DESCRIPTION_LENGTH}
                    disabled={!canEdit || busy}
                    aria-invalid={Boolean(metadataValidation.description)}
                    resize="vertical"
                    onChange={(_, data) => setDictionaryDescription(data.value)}
                  />
                </PushField>
              </div>
            </section>

            <section
              className={styles.usageSection}
              aria-labelledby="push-dictionary-usage-heading"
            >
              <div className={styles.usageHeading}>
                <div>
                  <PushText
                    id="push-dictionary-usage-heading"
                    as="h3"
                    size={500}
                    weight="semibold"
                  >
                    Связанные проверки
                  </PushText>
                  <PushText size={200}>
                    {selectedEvaluatorUsages.length > 0
                      ? `Используют справочник: ${selectedEvaluatorUsages.length}`
                      : 'Текущие и рабочие версии проверок не ссылаются на этот справочник.'}
                  </PushText>
                </div>
                <PushStatusBadge tone={selectedEvaluatorUsages.length > 0 ? 'warning' : 'neutral'}>
                  {selectedEvaluatorUsages.length > 0 ? 'Связь защищена' : 'Нет связей'}
                </PushStatusBadge>
              </div>
              {selectedEvaluatorUsages.length > 0 && (
                <DataTable<PushProjectDictionaryEvaluatorUsage>
                  ariaLabel="Связанные проверки"
                  className={styles.usageTable}
                  data={selectedEvaluatorUsages}
                  columns={evaluatorUsageColumns}
                  getItemId={usage => `${usage.evaluatorCode}-${usage.versionId}`}
                  pagination={{ initialPageSize: 100 }}
                  compact
                />
              )}
              <PushText size={200} className={styles.usageNote}>
                Опубликованные версии справочника неизменяемы и не удаляются.
                Новые значения выпускаются отдельной версией, поэтому уже
                выполненные аудиты сохраняют точную исходную связь.
              </PushText>
            </section>

            {selectedDraft ? (
              <PushFeedbackBanner
                intent={canEdit && isDirty ? 'warning' : 'info'}
                title={!canEdit
                  ? 'Черновик — только для просмотра'
                  : isDirty ? 'Есть несохранённые изменения' : 'Редактируется черновик'}
              >
                {canEdit
                  ? 'Сохраните изменения перед переходом. В проверках они появятся только после публикации версии.'
                  : 'У вас нет прав на изменение этого черновика. Значения доступны только для просмотра.'}
              </PushFeedbackBanner>
            ) : (
              <PushFeedbackBanner
                intent="info"
                title={selectedPublished ? 'Опубликованная версия — только для просмотра' : 'Версий пока нет'}
              >
                {canEdit
                  ? 'Создайте черновик, чтобы изменить значения и подготовить новую версию.'
                  : 'У вас нет прав на изменение справочника.'}
              </PushFeedbackBanner>
            )}

            {validation.hasErrors && editableDraft && (
              <PushFeedbackBanner intent="error" title="Нельзя сохранить изменения">
                {validation.exceedsLimit
                  ? `В справочнике может быть не более ${MAX_ENTRIES.toLocaleString('ru-RU')} записей.`
                  : 'Исправьте отмеченные поля. Значения должны быть уникальными, а для таблицы замен нужны обе колонки.'}
              </PushFeedbackBanner>
            )}
            {error && (
              <PushFeedbackBanner intent="error" title="Операция не выполнена">
                {error}
              </PushFeedbackBanner>
            )}
            {notice && (
              <PushFeedbackBanner intent="success" title="Готово">
                {notice}
              </PushFeedbackBanner>
            )}

            <section className={styles.entriesSection}>
              <div className={styles.entriesHeading}>
                <div>
                  <PushText as="h3" size={500} weight="semibold">Значения</PushText>
                  <PushText size={200}>
                    {editableDraft
                      ? `${entries.length.toLocaleString('ru-RU')} из ${MAX_ENTRIES.toLocaleString('ru-RU')} записей`
                      : `Записей: ${entries.length.toLocaleString('ru-RU')}`}
                  </PushText>
                </div>
                {editableDraft && (
                  <PushButton
                    appearance="secondary"
                    icon={<Plus />}
                    disabled={busy || entries.length >= MAX_ENTRIES}
                    title={entries.length >= MAX_ENTRIES
                      ? `Достигнут лимит: ${MAX_ENTRIES.toLocaleString('ru-RU')} записей`
                      : undefined}
                    onClick={() => setEntries(current => [...current, newEntry()])}
                  >
                    Добавить строку
                  </PushButton>
                )}
              </div>
              {entries.length === 0 ? (
                <PushPageState
                  kind="empty"
                  variant="compact"
                  title="Значений пока нет"
                  description={editableDraft
                    ? 'Добавьте первую строку, чтобы подготовить справочник к публикации.'
                    : 'Создайте черновик, чтобы добавить значения.'}
                  actionLabel={editableDraft && !busy ? 'Добавить строку' : undefined}
                  onAction={editableDraft && !busy
                    ? () => setEntries([newEntry()])
                    : undefined}
                />
              ) : (
                <div
                  className={styles.entriesTable}
                  role="table"
                  aria-label="Значения справочника"
                  aria-rowcount={entries.length + 1}
                >
                  <div
                    className={`${styles.entryHeader} ${selected.editor === 'TWO_COLUMN_TABLE'
                      ? styles.entryRowTwoColumn : ''}`}
                    role="row"
                  >
                    <span role="columnheader">Значение</span>
                    {selected.editor === 'TWO_COLUMN_TABLE' && <span role="columnheader">Замена</span>}
                    <span role="columnheader">Комментарий</span>
                    <span role="columnheader" aria-label="Действия" />
                  </div>
                  {entries.map((entry, index) => {
                    const entryValidation = validation.byEntryId.get(entry.entryId) ?? {};
                    return (
                      <div
                        className={`${styles.entryRow} ${selected.editor === 'TWO_COLUMN_TABLE'
                          ? styles.entryRowTwoColumn : ''}`}
                        role="row"
                        key={entry.entryId}
                      >
                        <div className={styles.entryCell} role="cell">
                          <span className={styles.mobileFieldLabel} aria-hidden="true">Значение</span>
                          {editableDraft ? (
                            <PushField
                              className={styles.entryField}
                              validationMessage={entryValidation.term}
                              validationState={entryValidation.term ? 'error' : 'none'}
                            >
                              <PushInput
                                aria-label={`Значение строки ${index + 1}`}
                                aria-invalid={Boolean(entryValidation.term)}
                                value={entry.term}
                                disabled={busy}
                                maxLength={MAX_TERM_LENGTH}
                                onChange={(_, data) => setEntries(current => current.map(item => (
                                  item.entryId === entry.entryId ? { ...item, term: data.value } : item
                                )))}
                              />
                            </PushField>
                          ) : (
                            <span className={styles.readOnlyValue}>{entry.term}</span>
                          )}
                        </div>
                        {selected.editor === 'TWO_COLUMN_TABLE' && (
                          <div className={styles.entryCell} role="cell">
                            <span className={styles.mobileFieldLabel} aria-hidden="true">Замена</span>
                            {editableDraft ? (
                              <PushField
                                className={styles.entryField}
                                validationMessage={entryValidation.value}
                                validationState={entryValidation.value ? 'error' : 'none'}
                              >
                                <PushInput
                                  aria-label={`Замена строки ${index + 1}`}
                                  aria-invalid={Boolean(entryValidation.value)}
                                  value={entry.value ?? ''}
                                  disabled={busy}
                                  maxLength={MAX_VALUE_LENGTH}
                                  onChange={(_, data) => setEntries(current => current.map(item => (
                                    item.entryId === entry.entryId
                                      ? { ...item, value: data.value || null } : item
                                  )))}
                                />
                              </PushField>
                            ) : (
                              <span className={styles.readOnlyValue}>{entry.value || '—'}</span>
                            )}
                          </div>
                        )}
                        <div className={styles.entryCell} role="cell">
                          <span className={styles.mobileFieldLabel} aria-hidden="true">Комментарий</span>
                          {editableDraft ? (
                            <PushField
                              className={styles.entryField}
                              validationMessage={entryValidation.note}
                              validationState={entryValidation.note ? 'error' : 'none'}
                            >
                              <PushInput
                                aria-label={`Комментарий строки ${index + 1}`}
                                aria-invalid={Boolean(entryValidation.note)}
                                value={entry.note ?? ''}
                                disabled={busy}
                                maxLength={MAX_VALUE_LENGTH}
                                onChange={(_, data) => setEntries(current => current.map(item => (
                                  item.entryId === entry.entryId
                                    ? { ...item, note: data.value || null } : item
                                )))}
                              />
                            </PushField>
                          ) : (
                            <span className={styles.readOnlyValue}>{entry.note || '—'}</span>
                          )}
                        </div>
                        <div className={styles.entryActionCell} role="cell">
                          {editableDraft && (
                            <PushButton
                              appearance="subtle"
                              icon={<Trash2 />}
                              aria-label={`Удалить строку ${index + 1}`}
                              disabled={busy}
                              onClick={() => setEntries(current => current.filter(
                                item => item.entryId !== entry.entryId,
                              ))}
                            />
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </section>
          </div>
        )}
      </DetailsDrawer>
    </PushQualitySectionShell>
  );
};

export default PushDictionariesWorkspace;
