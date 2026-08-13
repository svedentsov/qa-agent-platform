import {
  Button,
  Field,
  Input,
  Text,
} from '@fluentui/react-components';
import {
  Add20Regular,
  Delete20Regular,
  Save20Regular,
} from '@fluentui/react-icons';
import { useQueryClient } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import { AppDetailsDrawer, AppPageState, AppStatusBadge } from '../../components/fluent';
import { type ColumnDef } from '../../components/table';
import { SearchInput } from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  createPushProfileIdempotencyKey,
  createPushProjectDictionaryDraft,
  publishPushProjectDictionaryDraft,
  updatePushProjectDictionaryDraft,
  type PushProjectDictionaryType,
  type PushProjectDictionaryEntry,
  type PushProjectDictionaryState,
  type PushProjectDictionaryVersion,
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
  versions: PushProjectDictionaryVersion[];
};

const PROJECT_DICTIONARY_DEFINITIONS: Array<Omit<
  DictionaryDefinition,
  'editor' | 'state' | 'versions'
>> = [
  { type: 'COUNTRY_POLICY', label: 'Политика стран', description: 'Контекстные правила и ограничения для упоминаний стран.' },
  { type: 'HOLIDAY_POLICY', label: 'Политика праздников', description: 'Праздники, даты и допустимые формулировки.' },
  { type: 'LEGAL_REFERENCE', label: 'Юридические справки', description: 'Проверяемые юридические ограничения и разрешённые формулировки.' },
  { type: 'EMOJI_COMPATIBILITY_POLICY', label: 'Совместимые emoji', description: 'Emoji, совместимые с целевыми устройствами проекта.' },
  { type: 'PRODUCT_CATALOG', label: 'Каталог продуктов', description: 'Канонические названия и сведения о продуктах.' },
  { type: 'EDITORIAL_LEXICON', label: 'Редакционный словарь', description: 'Допустимые редакционные формулировки.' },
  { type: 'PAIN_WORD_LIST', label: 'Нежелательные слова', description: 'Слова, требующие предупреждения или замены.' },
  { type: 'BRAND_DICTIONARY', label: 'Бренды и написания', description: 'Правильные варианты брендов и продуктов.' },
  { type: 'WORD_REPLACEMENTS', label: 'Замены', description: 'Нежелательные варианты и рекомендуемые замены.' },
  { type: 'EXCEPTIONS', label: 'Исключения', description: 'Разрешённые исключения из правил.' },
  { type: 'EMOJI_ALLOWLIST', label: 'Разрешённые emoji', description: 'Проектный список разрешённых emoji.' },
];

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
  const foundation = usePushProfileFoundation(projectId);
  const catalogDefinitions = PROJECT_DICTIONARY_DEFINITIONS;
  const types = useMemo(
    () => catalogDefinitions.map(definition => definition.type),
    [catalogDefinitions],
  );
  const resources = usePushProjectDictionaryResources(projectId, types, true);
  const [query, setQuery] = useState('');
  const [selectedType, setSelectedType] = useState<PushProjectDictionaryType | null>(
    requestedDictionary && types.includes(requestedDictionary)
      ? requestedDictionary : null,
  );
  const [entries, setEntries] = useState<PushProjectDictionaryEntry[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  const rows = useMemo<DictionaryDefinition[]>(() => catalogDefinitions.map((definition, index) => {
    const state = resources.state.data?.find(item => item.type === definition.type) ?? null;
    return {
      ...definition,
      editor: state?.editor ?? null,
      state,
      versions: resources.versions[index]?.data ?? [],
    };
  }).filter(row => {
    const normalized = query.trim().toLocaleLowerCase('ru-RU');
    return !normalized
      || row.label.toLocaleLowerCase('ru-RU').includes(normalized)
      || row.description.toLocaleLowerCase('ru-RU').includes(normalized)
      || row.type.toLocaleLowerCase('ru-RU').includes(normalized);
  }), [catalogDefinitions, query, resources.state.data, resources.versions]);

  const selected = rows.find(row => row.type === selectedType)
    ?? catalogDefinitions.map((definition, index) => {
      const state = resources.state.data?.find(item => item.type === definition.type) ?? null;
      return {
        ...definition,
        editor: state?.editor ?? null,
        state,
        versions: resources.versions[index]?.data ?? [],
      };
    }).find(row => row.type === selectedType)
    ?? null;

  useEffect(() => {
    setSelectedType(
      requestedDictionary && types.includes(requestedDictionary)
        ? requestedDictionary : null,
    );
  }, [requestedDictionary, types]);

  useEffect(() => {
    if (!selected) return;
    setEntries((selected.state?.draft?.entries
      ?? selected.state?.latestPublished?.entries
      ?? []).map(entry => ({ ...entry })));
    setError('');
    setNotice('');
  }, [selected?.state?.draft?.id, selected?.state?.draft?.revision, selectedType]);

  const canEdit = capabilityAllowed(
    foundation.capabilities.data?.operations,
    'EDIT_PROJECT_DICTIONARIES',
  ) && Boolean(selected?.editor);

  const invalidate = async (type: PushProjectDictionaryType) => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: pushProfileKeys.dictionaries(projectId) }),
      queryClient.invalidateQueries({ queryKey: pushProfileKeys.dictionaryVersions(projectId, type) }),
    ]);
  };

  const createDraft = async () => {
    if (!selected || busy || !canEdit) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await createPushProjectDictionaryDraft(
        projectId,
        selected.type,
        selected.state?.latestPublished?.id ?? null,
        entries,
        createPushProfileIdempotencyKey(`dictionary-${selected.type.toLowerCase()}-create`),
      );
      await invalidate(selected.type);
      setNotice('Черновик справочника создан.');
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось создать черновик справочника.'));
    } finally {
      setBusy(false);
    }
  };

  const saveDraft = async () => {
    const draft = selected?.state?.draft;
    if (!selected || !draft || busy || !canEdit) return null;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const saved = await updatePushProjectDictionaryDraft(
        projectId,
        draft.id,
        `"push-project-dictionary-draft-${draft.revision}"`,
        entries,
      );
      await invalidate(selected.type);
      setNotice('Изменения справочника сохранены.');
      return saved;
    } catch (caught) {
      setError(pushErrorText(caught, 'Не удалось сохранить справочник.'));
      return null;
    } finally {
      setBusy(false);
    }
  };

  const publishDraft = async () => {
    const draft = selected?.state?.draft;
    if (!selected || !draft || busy || !canEdit) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const saved = await updatePushProjectDictionaryDraft(
        projectId,
        draft.id,
        `"push-project-dictionary-draft-${draft.revision}"`,
        entries,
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
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnDef<DictionaryDefinition>[]>(() => ([
    {
      key: 'label', label: 'Справочник', width: 'minmax(260px, 2fr)', sortable: true,
      visible: true, order: 1,
      render: row => <strong>{row.label}</strong>,
    },
    {
      key: 'type', label: 'Код', width: 'minmax(210px, 1.3fr)', sortable: true,
      visible: true, order: 2,
      render: row => <code>{row.type}</code>,
    },
    {
      key: 'editor', label: 'Структура', width: 'minmax(160px, 1fr)', sortable: true,
      visible: true, order: 3,
      render: row => row.editor === 'TWO_COLUMN_TABLE'
        ? 'Термин и замена'
        : row.editor === 'CHIPS' ? 'Список значений' : '—',
    },
    {
      key: 'entries', label: 'Записей', width: '100px', sortable: true,
      visible: true, order: 4,
      render: row => row.state?.draft?.entries.length
        ?? row.state?.latestPublished?.entries.length
        ?? 0,
    },
    {
      key: 'draft', label: 'Черновик', width: '130px', sortable: true,
      visible: true, order: 5,
      render: row => row.state?.draft
        ? <AppStatusBadge tone="warning">Редакция {row.state.draft.revision}</AppStatusBadge>
        : '—',
    },
    {
      key: 'version', label: 'Опубликовано', width: '140px', sortable: true,
      visible: true, order: 6,
      render: row => row.state?.latestPublished
        ? <AppStatusBadge tone="success">Версия {row.state.latestPublished.version}</AppStatusBadge>
        : 'Нет версии',
    },
  ]), []);

  return (
    <PushQualitySectionShell
      activeSection="dictionaries"
      title="Справочники"
      projectId={projectId}
      onProjectChange={(nextProjectId) => {
        setStoredProjectId(nextProjectId || null);
        navigate(`/ai-agent-testing/push-quality/dictionaries${nextProjectId
          ? `?projectId=${encodeURIComponent(nextProjectId)}` : ''}`);
      }}
    >
      <div className={styles.workspace}>
        <header className={styles.intro}>
          <div>
            <Text as="h2" size={700} weight="semibold">Справочники проекта</Text>
            <Text>
              Создавайте и публикуйте версии наборов значений, которые используют проверки и профили.
            </Text>
          </div>
        </header>
        {!projectId ? (
          <AppPageState className={styles.pageState} kind="empty" title="Выберите проект" />
        ) : foundation.catalog.isLoading || resources.state.isLoading ? (
          <AppPageState className={styles.pageState} kind="loading" title="Загружаем справочники…" />
        ) : foundation.catalog.isError || resources.state.isError ? (
          <AppPageState
            className={styles.pageState}
            kind="error"
            title="Не удалось загрузить справочники"
            description={pushErrorText(
              foundation.catalog.error ?? resources.state.error,
              'Повторите загрузку страницы.',
            )}
          />
        ) : (
          <PushDataTable<DictionaryDefinition>
            ariaLabel="Справочники проекта"
            tableId="push-project-dictionaries-v1"
            className={styles.dictionaryTable}
            data={rows}
            defaultColumns={columns}
            configurable={false}
            paginationClassName={styles.dictionaryPagination}
            pagination={{ initialPageSize: 10 }}
            getItemId={row => row.type}
            onRowClick={row => navigate(
              `/ai-agent-testing/push-quality/dictionaries?projectId=${encodeURIComponent(
                projectId,
              )}&dictionary=${encodeURIComponent(row.type)}`,
            )}
            detailingIds={selectedType ? new Set([selectedType]) : undefined}
            emptyMessage="Справочники не найдены."
            toolbar={{
              left: (
                <SearchInput
                  aria-label="Поиск справочников"
                  value={query}
                  onChange={event => setQuery(event.target.value)}
                  placeholder="Название или код..."
                />
              ),
            }}
          />
        )}
      </div>

      <AppDetailsDrawer
        open={Boolean(selected)}
        onOpenChange={open => {
          if (!open) navigate(
            `/ai-agent-testing/push-quality/dictionaries?projectId=${encodeURIComponent(projectId)}`,
          );
        }}
        title={selected?.label ?? 'Настройка справочника'}
        ariaLabel={selected?.label ?? 'Настройка справочника'}
        size="large"
        modalType="non-modal"
        actions={selected && canEdit ? (
          selected.state?.draft ? (
            <>
              <Button appearance="secondary" icon={<Save20Regular />} disabled={busy} onClick={() => { void saveDraft(); }}>
                Сохранить
              </Button>
              <Button appearance="primary" disabled={busy || entries.length === 0} onClick={() => { void publishDraft(); }}>
                Опубликовать версию
              </Button>
            </>
          ) : (
            <Button appearance="primary" icon={<Add20Regular />} disabled={busy} onClick={() => { void createDraft(); }}>
              Создать черновик
            </Button>
          )
        ) : undefined}
      >
        {selected && (
          <div className={styles.drawerContent}>
            <section className={styles.summary}>
              <Text>{selected.description}</Text>
              <dl>
                <div><dt>Код</dt><dd><code>{selected.type}</code></dd></div>
                <div><dt>Структура</dt><dd>{selected.editor === 'TWO_COLUMN_TABLE'
                  ? 'Термин и замена'
                  : selected.editor === 'CHIPS' ? 'Список значений' : '—'}</dd></div>
                <div><dt>Последняя версия</dt><dd>{selected.state?.latestPublished?.version ?? 'Нет'}</dd></div>
                <div><dt>Всего версий</dt><dd>{selected.versions.length}</dd></div>
              </dl>
            </section>
            {error && <Text role="alert" className={styles.error}>{error}</Text>}
            {notice && <Text role="status" className={styles.notice}>{notice}</Text>}
            <section className={styles.entriesSection}>
              <div className={styles.entriesHeading}>
                <div>
                  <Text as="h3" size={500} weight="semibold">Значения</Text>
                  <Text size={200}>Записей: {entries.length}</Text>
                </div>
                {selected.state?.draft && canEdit && (
                  <Button
                    appearance="secondary"
                    icon={<Add20Regular />}
                    onClick={() => setEntries(current => [...current, newEntry()])}
                  >
                    Добавить строку
                  </Button>
                )}
              </div>
              {entries.length === 0 ? (
                <AppPageState kind="empty" title="Значений пока нет" />
              ) : (
                <div className={styles.entriesTable} role="table" aria-label="Значения справочника">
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
                  {entries.map((entry, index) => (
                    <div
                      className={`${styles.entryRow} ${selected.editor === 'TWO_COLUMN_TABLE'
                        ? styles.entryRowTwoColumn : ''}`}
                      role="row"
                      key={entry.entryId}
                    >
                      <Field>
                        <Input
                          aria-label={`Значение строки ${index + 1}`}
                          value={entry.term}
                          readOnly={!selected.state?.draft || !canEdit}
                          onChange={(_, data) => setEntries(current => current.map(item => (
                            item.entryId === entry.entryId ? { ...item, term: data.value } : item
                          )))}
                        />
                      </Field>
                      {selected.editor === 'TWO_COLUMN_TABLE' && (
                        <Field>
                          <Input
                            aria-label={`Замена строки ${index + 1}`}
                            value={entry.value ?? ''}
                            readOnly={!selected.state?.draft || !canEdit}
                            onChange={(_, data) => setEntries(current => current.map(item => (
                              item.entryId === entry.entryId
                                ? { ...item, value: data.value || null } : item
                            )))}
                          />
                        </Field>
                      )}
                      <Field>
                        <Input
                          aria-label={`Комментарий строки ${index + 1}`}
                          value={entry.note ?? ''}
                          readOnly={!selected.state?.draft || !canEdit}
                          onChange={(_, data) => setEntries(current => current.map(item => (
                            item.entryId === entry.entryId
                              ? { ...item, note: data.value || null } : item
                          )))}
                        />
                      </Field>
                      {selected.state?.draft && canEdit && (
                        <Button
                          appearance="subtle"
                          icon={<Delete20Regular />}
                          aria-label={`Удалить строку ${index + 1}`}
                          onClick={() => setEntries(current => current.filter(item => item.entryId !== entry.entryId))}
                        />
                      )}
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>
        )}
      </AppDetailsDrawer>
    </PushQualitySectionShell>
  );
};

export default PushDictionariesWorkspace;
