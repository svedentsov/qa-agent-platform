import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Archive,
  BookOpen,
  Copy,
  Download,
  FileText,
  Filter,
  MoreHorizontal,
  Plus,
  Save,
  Search,
  Trash2,
} from 'lucide-react';
import { Button } from '../../components/elements';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useRouter } from '../../hooks/useRouter';
import type { SkillFile } from './skillApiTypes';
import { CUSTOM_AGENTS_CHANGED_EVENT, readCustomAgents, type CustomAgentRecord } from '../agents/customAgents';
import {
  archiveSkill,
  commitSkillImport,
  createSkillTemplate,
  getSkillDetail,
  loadSkills,
  previewSkillImport,
  readSkills,
  saveSkill,
  saveSkillVersion,
  SKILLS_CHANGED_EVENT,
  slugifySkill,
  updateSkillMetadata,
  type SkillImportPreview,
  type SkillRecord,
} from './skillLibrary';
import styles from './SkillsPage.module.css';

type CreateMode = 'manual' | 'url' | 'runtime';
type SourceFilter = 'all' | 'manual' | 'url' | 'runtime';
type StatusFilter = 'active' | 'archived' | 'disabled' | 'all';

interface ManualDraft {
  slug: string;
  name: string;
  description: string;
  skillMd: string;
  files: SkillFile[];
}

const emptyManual = (): ManualDraft => ({
  slug: '',
  name: '',
  description: '',
  skillMd: createSkillTemplate('', ''),
  files: [],
});

const skillIdFromPath = (pathname: string) => {
  const match = pathname.match(/^\/skills\/([^/]+)$/);
  return match ? decodeURIComponent(match[1]) : null;
};

const emptyFile = (): SkillFile => ({
  path: '',
  mimeType: 'text/plain',
  contentText: '',
});

const isFileDraftTouched = (file: SkillFile) =>
  file.path.trim().length > 0 ||
  file.contentText.trim().length > 0 ||
  (file.mimeType.trim().length > 0 && file.mimeType.trim() !== 'text/plain');

const prepareFileDrafts = (files: SkillFile[]) =>
  files.reduce<SkillFile[]>((prepared, file, index) => {
    if (!isFileDraftTouched(file)) {
      return prepared;
    }

    const path = file.path.trim();
    if (!path) {
      throw new Error(`Укажите путь для файла ${index + 1}.`);
    }

    prepared.push({
      ...file,
      path,
      mimeType: file.mimeType.trim() || 'text/plain',
      contentText: file.contentText ?? '',
    });
    return prepared;
  }, []);

const filesChanged = (left: SkillFile[], right: SkillFile[]) => JSON.stringify(left) !== JSON.stringify(right);

const formatSkillDate = (value: string) => {
  if (!value) {
    return 'нет данных';
  }
  return new Date(value).toLocaleString('ru-RU');
};

const pluralRu = (count: number, one: string, few: string, many: string) => {
  const abs = Math.abs(count);
  const mod10 = abs % 10;
  const mod100 = abs % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return one;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return few;
  }
  return many;
};

const formatRelativeTime = (value: string) => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return 'нет данных';
  }
  const seconds = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000));
  if (seconds < 45) {
    return 'только что';
  }
  const units = [
    { seconds: 60, one: 'мин', few: 'мин', many: 'мин' },
    { seconds: 60 * 60, one: 'ч', few: 'ч', many: 'ч' },
    { seconds: 60 * 60 * 24, one: 'дн', few: 'дн', many: 'дн' },
    { seconds: 60 * 60 * 24 * 30, one: 'мес', few: 'мес', many: 'мес' },
  ];
  for (let index = units.length - 1; index >= 0; index -= 1) {
    const unit = units[index];
    if (seconds >= unit.seconds) {
      const count = Math.floor(seconds / unit.seconds);
      return `${count} ${pluralRu(count, unit.one, unit.few, unit.many)} назад`;
    }
  }
  return 'только что';
};

const truncateId = (value: string) => `${value.slice(0, 8)}...`;

const sourceLabel = (skill: Pick<SkillRecord, 'sourceType' | 'sourceHost'>) => {
  if (skill.sourceType === 'url') {
    return skill.sourceHost ? `Импорт · ${skill.sourceHost}` : 'Импорт';
  }
  if (skill.sourceType === 'runtime') {
    return 'Рантайм';
  }
  return 'Вручную';
};

const validationStatusLabel = (status: SkillRecord['validationStatus']) => {
  if (status === 'valid') {
    return 'валиден';
  }
  if (status === 'invalid') {
    return 'ошибка';
  }
  return 'предупреждение';
};

const formatFileCount = (count: number) => `${count} ${pluralRu(count, 'файл', 'файла', 'файлов')}`;

const formatAgentCount = (count: number) => `${count} ${pluralRu(count, 'агент', 'агента', 'агентов')}`;

const formatAttachedAgentsLabel = (count: number) => {
  if (count === 0) {
    return '— не используется';
  }
  return formatAgentCount(count);
};

const agentsLabel = (count: number) => {
  if (count === 0) {
    return '— не используется';
  }
  return formatAgentCount(count);
};

export const SkillsPage: React.FC = () => {
  const { pathname, navigate } = useRouter();
  const setTitle = usePageTitleStore((state) => state.setTitle);
  const routeSkillId = skillIdFromPath(pathname);
  const [skills, setSkills] = useState<SkillRecord[]>(() => readSkills());
  const [selectedId, setSelectedId] = useState<string | null>(routeSkillId);
  const [selectedSkill, setSelectedSkill] = useState<SkillRecord | null>(null);
  const [query, setQuery] = useState('');
  const [sourceFilter, setSourceFilter] = useState<SourceFilter>('all');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('active');
  const [mode, setMode] = useState<CreateMode>('manual');
  const [createOpen, setCreateOpen] = useState(false);
  const [manual, setManual] = useState<ManualDraft>(emptyManual);
  const [importUrl, setImportUrl] = useState('');
  const [importPreview, setImportPreview] = useState<SkillImportPreview | null>(null);
  const [importOverrides, setImportOverrides] = useState({ slug: '', name: '', description: '' });
  const [error, setError] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [isBusy, setIsBusy] = useState(false);
  const [editDraft, setEditDraft] = useState<SkillRecord | null>(null);
  const [fileDrafts, setFileDrafts] = useState<SkillFile[]>([]);
  const [selectedFileIndex, setSelectedFileIndex] = useState<number | null>(null);
  const [customAgents, setCustomAgents] = useState<CustomAgentRecord[]>(() => readCustomAgents());
  const skillEditorRef = useRef<HTMLTextAreaElement | null>(null);
  const fileDraftRefs = useRef<Array<HTMLDivElement | null>>([]);

  useEffect(() => {
    setTitle('Скилы');
    return () => setTitle(null);
  }, [setTitle]);

  useEffect(() => {
    if (!createOpen) {
      return undefined;
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        setCreateOpen(false);
      }
    };

    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [createOpen]);

  useEffect(() => {
    setSelectedId(routeSkillId);
  }, [routeSkillId]);

  const refreshSkills = async () => {
    setIsLoading(true);
    setError(null);
    try {
      const loaded = await loadSkills({
        query,
        sourceType: sourceFilter === 'all' ? undefined : sourceFilter,
        status: statusFilter === 'all' ? undefined : statusFilter,
      });
      setSkills(loaded);
    } catch (refreshError) {
      setError(refreshError instanceof Error ? refreshError.message : 'Не удалось загрузить скилы.');
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    void refreshSkills();
    const refreshFromEvent = () => setSkills(readSkills());
    window.addEventListener(SKILLS_CHANGED_EVENT, refreshFromEvent);
    return () => window.removeEventListener(SKILLS_CHANGED_EVENT, refreshFromEvent);
  }, []);

  useEffect(() => {
    const refreshCustomAgents = () => setCustomAgents(readCustomAgents());
    window.addEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
    window.addEventListener('storage', refreshCustomAgents);
    return () => {
      window.removeEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
      window.removeEventListener('storage', refreshCustomAgents);
    };
  }, []);

  useEffect(() => {
    const timeoutId = window.setTimeout(() => {
      void refreshSkills();
    }, 250);
    return () => window.clearTimeout(timeoutId);
  }, [query, sourceFilter, statusFilter]);

  useEffect(() => {
    setSelectedFileIndex(null);
    fileDraftRefs.current = [];
    if (!selectedId) {
      setSelectedSkill(null);
      setEditDraft(null);
      setFileDrafts([]);
      return;
    }
    let active = true;
    setError(null);
    getSkillDetail(selectedId)
      .then((detail) => {
        if (!active) {
          return;
        }
        setSelectedSkill(detail);
        setEditDraft(detail);
        setFileDrafts(detail.files.map((file) => ({
          path: file.path,
          mimeType: file.mimeType || 'text/plain',
          contentText: file.contentText || '',
          sizeBytes: file.sizeBytes,
          sha256: file.sha256,
        })));
      })
      .catch((detailError) => {
        if (active) {
          setError(detailError instanceof Error ? detailError.message : 'Не удалось загрузить детали скила.');
        }
      });
    return () => {
      active = false;
    };
  }, [selectedId]);

  const filteredSkills = useMemo(() => skills, [skills]);
  const customAgentsById = useMemo(() => new Map(customAgents.map((agent) => [agent.id, agent])), [customAgents]);
  const isDetailRoute = Boolean(selectedId);

  const selectSkill = (skill: SkillRecord) => {
    setCreateOpen(false);
    setSelectedId(skill.id);
    navigate(`/skills/${encodeURIComponent(skill.id)}`);
  };

  const openAgentBuilder = (agentId: string) => {
    navigate(`/agents/builder/${encodeURIComponent(agentId)}`);
  };

  const openCreate = (nextMode: CreateMode = 'manual') => {
    setMode(nextMode);
    setCreateOpen(true);
  };

  const handleCreateManual = async () => {
    setIsBusy(true);
    setError(null);
    try {
      const created = await saveSkill({
        slug: manual.slug || slugifySkill(manual.name),
        name: manual.name,
        description: manual.description,
        skillMd: manual.skillMd,
        files: prepareFileDrafts(manual.files),
      });
      setManual(emptyManual());
      setCreateOpen(false);
      setSelectedId(created.id);
      navigate(`/skills/${encodeURIComponent(created.id)}`);
    } catch (createError) {
      setError(createError instanceof Error ? createError.message : 'Не удалось создать скил.');
    } finally {
      setIsBusy(false);
    }
  };

  const handlePreviewImport = async () => {
    setIsBusy(true);
    setError(null);
    try {
      const preview = await previewSkillImport(importUrl);
      setImportPreview(preview);
      setImportOverrides({
        slug: preview.slug || '',
        name: preview.name || '',
        description: preview.description || '',
      });
    } catch (previewError) {
      setError(previewError instanceof Error ? previewError.message : 'Не удалось подготовить импорт.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleCommitImport = async () => {
    if (!importPreview?.previewToken) {
      return;
    }
    setIsBusy(true);
    setError(null);
    try {
      const imported = await commitSkillImport(importPreview.previewToken, importOverrides);
      setImportUrl('');
      setImportPreview(null);
      setCreateOpen(false);
      setSelectedId(imported.id);
      navigate(`/skills/${encodeURIComponent(imported.id)}`);
    } catch (commitError) {
      setError(commitError instanceof Error ? commitError.message : 'Не удалось импортировать скил.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleSaveVersion = async () => {
    if (!editDraft || !selectedSkill) {
      return;
    }
    setIsBusy(true);
    setError(null);
    try {
      let updated = selectedSkill;
      if (
        editDraft.name !== selectedSkill.name ||
        editDraft.description !== selectedSkill.description ||
        editDraft.status !== selectedSkill.status ||
        editDraft.visibility !== selectedSkill.visibility
      ) {
        updated = await updateSkillMetadata(selectedSkill.id, {
          name: editDraft.name,
          description: editDraft.description,
          status: editDraft.status,
          visibility: editDraft.visibility,
        });
      }
      const preparedFiles = prepareFileDrafts(fileDrafts);
      const shouldCreateVersion =
        editDraft.skillMd !== selectedSkill.skillMd ||
        filesChanged(preparedFiles, selectedSkill.files);
      if (shouldCreateVersion) {
        updated = await saveSkillVersion(selectedSkill.id, {
          skillMd: editDraft.skillMd,
          files: preparedFiles,
          summary: `Сохранено из редактора скилов ${new Date().toISOString()}`,
        });
      }
      setSelectedSkill(updated);
      setEditDraft(updated);
      setFileDrafts(updated.files);
      await refreshSkills();
    } catch (saveError) {
      setError(saveError instanceof Error ? saveError.message : 'Не удалось сохранить скил.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleArchive = async () => {
    if (!selectedSkill || !window.confirm(`Архивировать скил "${selectedSkill.name}"?`)) {
      return;
    }
    setIsBusy(true);
    setError(null);
    try {
      await archiveSkill(selectedSkill.id);
      await refreshSkills();
    } catch (archiveError) {
      setError(archiveError instanceof Error ? archiveError.message : 'Не удалось архивировать скил.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleDuplicate = async () => {
    if (!selectedSkill) {
      return;
    }
    setIsBusy(true);
    setError(null);
    try {
      const suffix = Date.now().toString(36);
      const duplicated = await saveSkill({
        slug: `${slugifySkill(selectedSkill.slug || selectedSkill.name)}-${suffix}`,
        name: `${selectedSkill.name} копия`,
        description: selectedSkill.description,
        skillMd: selectedSkill.skillMd,
        files: selectedSkill.files.map((file) => ({
          path: file.path,
          mimeType: file.mimeType || 'text/plain',
          contentText: file.contentText || '',
          executable: file.executable,
        })),
      });
      setSelectedId(duplicated.id);
      navigate(`/skills/${encodeURIComponent(duplicated.id)}`);
    } catch (duplicateError) {
      setError(duplicateError instanceof Error ? duplicateError.message : 'Не удалось дублировать скил.');
    } finally {
      setIsBusy(false);
    }
  };

  const updateFileDraft = (index: number, patch: Partial<SkillFile>) => {
    setFileDrafts((current) => current.map((file, fileIndex) => (
      fileIndex === index ? { ...file, ...patch } : file
    )));
  };

  const focusDetailFile = (index: number | null) => {
    setSelectedFileIndex(index);

    window.requestAnimationFrame(() => {
      const target = index === null ? skillEditorRef.current : fileDraftRefs.current[index];
      if (!target) {
        return;
      }

      target.scrollIntoView({ behavior: 'smooth', block: 'center' });
      if (index === null) {
        skillEditorRef.current?.focus({ preventScroll: true });
        return;
      }

      const focusTarget = target.querySelector('input, textarea') as HTMLElement | null;
      focusTarget?.focus({ preventScroll: true });
    });
  };

  const addFileDraft = () => {
    const nextIndex = fileDrafts.length;
    setFileDrafts((current) => [...current, emptyFile()]);
    focusDetailFile(nextIndex);
  };

  const removeFileDraft = (index: number) => {
    setFileDrafts((current) => current.filter((_, fileIndex) => fileIndex !== index));
    setSelectedFileIndex((current) => {
      if (current === null) {
        return current;
      }
      if (current === index) {
        return null;
      }
      return current > index ? current - 1 : current;
    });
  };

  const statusClass = (skill: SkillRecord) => [
    styles.badge,
    skill.validationStatus === 'warning' ? styles.badgeWarning : '',
    skill.validationStatus === 'invalid' ? styles.badgeInvalid : '',
    skill.status !== 'active' ? styles.badgeMuted : '',
  ].filter(Boolean).join(' ');

  const renderManualCreate = () => (
    <div className={styles.form}>
      <div className={styles.splitFields}>
        <div className={styles.field}>
          <label>Название</label>
          <input
            className={styles.input}
            value={manual.name}
            onChange={(event) => {
              const name = event.target.value;
              setManual((current) => ({
                ...current,
                name,
                slug: current.slug || slugifySkill(name),
                skillMd: current.skillMd === createSkillTemplate(current.name, current.description)
                  ? createSkillTemplate(name, current.description)
                  : current.skillMd,
              }));
            }}
            placeholder="review-helper"
          />
        </div>
        <div className={styles.field}>
          <label>Идентификатор</label>
          <input
            className={styles.input}
            value={manual.slug}
            onChange={(event) => setManual((current) => ({ ...current, slug: slugifySkill(event.target.value) }))}
            placeholder="review-helper"
          />
        </div>
      </div>
      <div className={styles.field}>
        <label>Описание</label>
        <input
          className={styles.input}
          value={manual.description}
          onChange={(event) => setManual((current) => ({ ...current, description: event.target.value }))}
          placeholder="Использовать, когда агенту нужны инструкции для ревью."
        />
      </div>
      <div className={styles.field}>
        <label>SKILL.md</label>
        <textarea
          className={styles.textarea}
          value={manual.skillMd}
          onChange={(event) => setManual((current) => ({ ...current, skillMd: event.target.value }))}
        />
      </div>
      <div className={styles.actions}>
        <Button type="button" variant="secondary" onClick={() => setCreateOpen(false)}>
          Отмена
        </Button>
        <Button type="button" variant="primary" loading={isBusy} onClick={handleCreateManual} disabled={!manual.name.trim()}>
          Создать скил
        </Button>
      </div>
    </div>
  );

  const renderImport = () => (
    <div className={styles.form}>
      <div className={styles.field}>
        <label>Ссылка на скил</label>
        <input
          className={styles.input}
          value={importUrl}
          onChange={(event) => setImportUrl(event.target.value)}
          placeholder="https://github.com/owner/repo/tree/main/skills/review-helper"
        />
      </div>
      <div className={styles.actions}>
        <Button
          type="button"
          variant="secondary"
          loading={isBusy}
          icon={<Download size={16} />}
          onClick={handlePreviewImport}
          disabled={!importUrl.trim()}
        >
          Проверить импорт
        </Button>
      </div>
      {importPreview && (
        <div className={styles.previewBox}>
          <div className={styles.splitFields}>
            <div className={styles.field}>
              <label>Идентификатор</label>
              <input
                className={styles.input}
                value={importOverrides.slug}
                onChange={(event) => setImportOverrides((current) => ({ ...current, slug: slugifySkill(event.target.value) }))}
              />
            </div>
            <div className={styles.field}>
              <label>Название</label>
              <input
                className={styles.input}
                value={importOverrides.name}
                onChange={(event) => setImportOverrides((current) => ({ ...current, name: event.target.value }))}
              />
            </div>
          </div>
          <div className={styles.field}>
            <label>Описание</label>
            <input
              className={styles.input}
              value={importOverrides.description}
              onChange={(event) => setImportOverrides((current) => ({ ...current, description: event.target.value }))}
            />
          </div>
          <p className={styles.description}>
            {importPreview.blocked
              ? importPreview.errorMessage
              : `${importPreview.sourceHost || 'Ссылка'} · ${formatFileCount(importPreview.files.length)} · ${validationStatusLabel(importPreview.validationStatus)}`}
          </p>
          {importPreview.warnings?.length > 0 && <p className={styles.description}>{importPreview.warnings.join(' ')}</p>}
          <textarea className={styles.textareaSmall} value={importPreview.skillMd || ''} readOnly />
          <div className={styles.actions}>
            <Button type="button" variant="secondary" onClick={() => setCreateOpen(false)}>
              Отмена
            </Button>
            <Button
              type="button"
              variant="primary"
              loading={isBusy}
              onClick={handleCommitImport}
              disabled={importPreview.blocked || !importPreview.previewToken}
            >
              Импортировать скил
            </Button>
          </div>
        </div>
      )}
    </div>
  );

  const renderCreatePanel = () => (
    <section className={styles.createPanel} aria-label="Создание скила">
      <div className={styles.createHeader}>
        <div>
          <strong>Новый скил</strong>
          <p>Инструкции, которые можно подключать к агентам в рабочей области.</p>
        </div>
        <button type="button" className={styles.iconButton} onClick={() => setCreateOpen(false)} aria-label="Закрыть панель создания скила">
          <MoreHorizontal size={16} />
        </button>
      </div>
      <div className={styles.modeTabs} aria-label="Способ создания скила">
        <button type="button" className={`${styles.modeTab} ${mode === 'manual' ? styles.modeTabActive : ''}`} onClick={() => setMode('manual')}>
          Создать вручную
        </button>
        <button type="button" className={`${styles.modeTab} ${mode === 'url' ? styles.modeTabActive : ''}`} onClick={() => setMode('url')}>
          Импорт по ссылке
        </button>
        <button type="button" className={styles.modeTab} disabled onClick={() => setMode('runtime')}>
          Копировать из рантайма
        </button>
      </div>
      {mode === 'manual' && renderManualCreate()}
      {mode === 'url' && renderImport()}
      {mode === 'runtime' && <p className={styles.empty}>Копирование из рантайма появится после подключения сканеров провайдеров.</p>}
    </section>
  );

  const renderSelectedFileEditor = () => {
    if (!editDraft) {
      return null;
    }

    if (selectedFileIndex === null) {
      return (
        <>
          <div className={styles.editorHeader}>
            <strong>SKILL.md</strong>
            <span className={statusClass(editDraft)}>{validationStatusLabel(editDraft.validationStatus)}</span>
          </div>
          {editDraft.validationMessages.length > 0 && <p className={styles.description}>{editDraft.validationMessages.join(' ')}</p>}
          <textarea
            ref={skillEditorRef}
            className={`${styles.skillEditor} ${styles.skillEditorActive}`}
            value={editDraft.skillMd}
            onChange={(event) => setEditDraft((current) => current && ({ ...current, skillMd: event.target.value }))}
            aria-label="SKILL.md"
          />
        </>
      );
    }

    const file = fileDrafts[selectedFileIndex];
    if (!file) {
      return (
        <div className={styles.emptySelectedFile}>
          <strong>Файл не выбран</strong>
          <p>Выберите файл слева или добавьте новый.</p>
        </div>
      );
    }

    return (
      <div
        key={`${file.path}-${selectedFileIndex}`}
        ref={(element) => {
          fileDraftRefs.current[selectedFileIndex] = element;
        }}
        className={`${styles.fileDraft} ${styles.fileDraftActive}`}
      >
        <div className={styles.editorHeader}>
          <strong>{file.path || `Без названия ${selectedFileIndex + 1}`}</strong>
          <button type="button" data-button-height="auto" data-button-width="auto" className={styles.iconButton} onClick={() => removeFileDraft(selectedFileIndex)} aria-label="Удалить файл">
            <Trash2 size={14} />
          </button>
        </div>
        <div className={styles.fileDraftFields}>
          <input
            className={styles.input}
            value={file.path}
            onChange={(event) => updateFileDraft(selectedFileIndex, { path: event.target.value })}
            placeholder="examples/checklist.md"
            aria-label="Путь файла"
          />
          <input
            className={styles.input}
            value={file.mimeType}
            onChange={(event) => updateFileDraft(selectedFileIndex, { mimeType: event.target.value })}
            placeholder="text/markdown"
            aria-label="MIME-тип файла"
          />
        </div>
        <textarea
          className={`${styles.textareaSmall} ${styles.fileContentEditor}`}
          value={file.contentText}
          onChange={(event) => updateFileDraft(selectedFileIndex, { contentText: event.target.value })}
          aria-label="Содержимое файла"
        />
      </div>
    );
  };

  const renderListPage = () => (
    <main className="data-table-page-shell">
      <div className="data-table-toolbar">
        <label className="data-table-search-control">
          <Search size={16} />
          <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Поиск скилов..." aria-label="Поиск скилов" />
        </label>
        <div className="data-table-toolbar-actions">
          <label className="data-table-filter-control">
            <Filter size={15} />
            <select value={sourceFilter} onChange={(event) => setSourceFilter(event.target.value as SourceFilter)} aria-label="Фильтр скилов по источнику">
              <option value="all">Источник</option>
              <option value="manual">Вручную</option>
              <option value="url">Импорт</option>
              <option value="runtime">Рантайм</option>
            </select>
          </label>
          <select className="data-table-select-control" value={statusFilter} onChange={(event) => setStatusFilter(event.target.value as StatusFilter)} aria-label="Фильтр скилов по статусу">
            <option value="active">Активные</option>
            <option value="all">Все статусы</option>
            <option value="disabled">Отключенные</option>
            <option value="archived">Архив</option>
          </select>
        </div>
      </div>
      {error && <p className={styles.error}>{error}</p>}
      <div className="data-table-frame data-table-responsive-cards">
        <div className="data-table-grid" role="table" aria-label="Скилы">
          <div className="data-table-grid-header data-table-grid--skills" role="row">
            <span role="columnheader">Название</span>
            <span role="columnheader">Используется</span>
            <span role="columnheader">Добавил</span>
            <span role="columnheader">Обновлено</span>
          </div>
          {filteredSkills.length > 0 ? filteredSkills.map((skill) => (
            <button
            key={skill.id}
            type="button"
            data-button-height="auto"
            className="data-table-grid-row data-table-grid--skills"
            onClick={() => selectSkill(skill)}
            role="row"
            >
              <span className="data-table-primary-cell" role="cell">
                <strong>{skill.name}</strong>
                {skill.description && <small>{skill.description}</small>}
              </span>
              <span className="data-table-muted-cell" role="cell">{agentsLabel(skill.attachedAgentsCount)}</span>
              <span className="data-table-inline-cell" role="cell">
                <span className="data-table-avatar">Р</span>
                <span>Рабочая область</span>
              </span>
              <span className="data-table-muted-cell" role="cell">{formatRelativeTime(skill.updatedAt)}</span>
            </button>
          )) : (
            <div className={styles.emptyState}>
              <BookOpen size={22} />
              <strong>{isLoading ? 'Загрузка скилов...' : 'Скилов пока нет'}</strong>
              <p>Многоразовые инструкции SKILL.md появятся здесь после создания или импорта.</p>
            </div>
          )}
        </div>
      </div>
      {createOpen && renderCreatePanel()}
    </main>
  );

  const renderDetailPage = () => {
    if (!editDraft) {
      return (
        <main className={styles.detailShell}>
          <div className={styles.detailHeader}>
            <button type="button" className={styles.breadcrumbButton} onClick={() => navigate('/skills')}>Скилы</button>
            <span className={styles.detailCrumb}>Загрузка...</span>
          </div>
          <p className={styles.emptyState}>Загрузка скила.</p>
        </main>
      );
    }

    return (
      <main className={styles.detailShell}>
        <div className={styles.detailHeader}>
          <button type="button" className={styles.breadcrumbButton} onClick={() => navigate('/skills')}>Скилы</button>
          <span className={styles.detailCrumb}>{editDraft.name}</span>
          <button type="button" data-button-height="auto" data-button-width="auto" className={styles.deleteButton} onClick={handleArchive} disabled={isBusy || editDraft.status === 'archived'} aria-label="Архивировать скил" title="Архивировать">
            <Trash2 size={15} />
          </button>
        </div>
        {error && <p className={styles.error}>{error}</p>}
        <div className={styles.detailGrid}>
          <aside className={styles.filesRail}>
            <div className={styles.filesRailHeader}>
              <span>Файлы · {fileDrafts.length + 1}</span>
              <button type="button" data-button-height="auto" data-button-width="auto" className={styles.iconButton} onClick={addFileDraft} aria-label="Добавить файл">
                <Plus size={15} />
              </button>
            </div>
            <button
              type="button"
              data-button-height="auto"
              className={`${styles.filePill} ${selectedFileIndex === null ? styles.filePillActive : ''}`}
              onClick={() => focusDetailFile(null)}
              aria-pressed={selectedFileIndex === null}
            >
              <FileText size={15} />
              SKILL.md
            </button>
            {fileDrafts.map((file, index) => (
              <button
                key={`${file.path}-${index}`}
                type="button"
                data-button-height="auto"
                className={`${styles.filePill} ${selectedFileIndex === index ? styles.filePillActive : ''}`}
                onClick={() => focusDetailFile(index)}
                aria-pressed={selectedFileIndex === index}
              >
                <FileText size={15} />
                {file.path || `Без названия ${index + 1}`}
              </button>
            ))}
          </aside>

          <section className={styles.editorPane}>
            <input
              className={styles.titleInput}
              value={editDraft.name}
              onChange={(event) => setEditDraft((current) => current && ({ ...current, name: event.target.value }))}
              placeholder="Название скила"
              aria-label="Название скила"
            />
            <div className={styles.field}>
              <label>Описание</label>
              <textarea
                className={styles.descriptionInput}
                value={editDraft.description}
                onChange={(event) => setEditDraft((current) => current && ({ ...current, description: event.target.value }))}
                placeholder="Одно предложение о том, когда агенту использовать этот скил..."
              />
            </div>
            <div className={styles.sourceLine}>
              <span>{sourceLabel(editDraft)}</span>
              <span>·</span>
              <span>Обновлено {formatRelativeTime(editDraft.updatedAt)}</span>
              <span>·</span>
              <span>рабочая область</span>
            </div>
            {renderSelectedFileEditor()}
          </section>

          <aside className={styles.metaPane}>
            <div className={styles.metaBlock}>
              <h2>Метаданные</h2>
              <dl className={styles.metaDefinition}>
                <div>
                  <dt>Создан</dt>
                  <dd>{formatRelativeTime(editDraft.createdAt)}</dd>
                </div>
                <div>
                  <dt>Обновлен</dt>
                  <dd>{formatRelativeTime(editDraft.updatedAt)}</dd>
                </div>
                <div>
                  <dt>Автор</dt>
                  <dd>Рабочая область</dd>
                </div>
                <div>
                  <dt>Файлы</dt>
                  <dd>{fileDrafts.length + 1}</dd>
                </div>
                <div>
                  <dt>ID</dt>
                  <dd>{truncateId(editDraft.id)}</dd>
                </div>
                <div>
                  <dt>Версия</dt>
                  <dd>v{editDraft.version}</dd>
                </div>
                <div>
                  <dt>Статус</dt>
                  <dd>
                    <select className={styles.inlineSelect} value={editDraft.status} onChange={(event) => setEditDraft((current) => current && ({ ...current, status: event.target.value as SkillRecord['status'] }))}>
                      <option value="active">активен</option>
                      <option value="disabled">отключен</option>
                      <option value="archived">архив</option>
                    </select>
                  </dd>
                </div>
                <div>
                  <dt>Доступ</dt>
                  <dd>
                    <select className={styles.inlineSelect} value={editDraft.visibility} onChange={(event) => setEditDraft((current) => current && ({ ...current, visibility: event.target.value as SkillRecord['visibility'] }))}>
                      <option value="workspace">рабочая область</option>
                      <option value="private">личный</option>
                    </select>
                  </dd>
                </div>
              </dl>
            </div>

            <div className={styles.metaBlock}>
              <h2>Источник</h2>
              <p>{sourceLabel(editDraft)}</p>
              {editDraft.sourceUrl && <a href={editDraft.sourceUrl} target="_blank" rel="noreferrer">{editDraft.sourceUrl}</a>}
            </div>

            <div className={styles.metaBlock}>
              <h2>Используется: {formatAttachedAgentsLabel(editDraft.attachedAgentsCount)}</h2>
              {editDraft.bindings.length > 0 ? (
                <div className={styles.bindingList}>
                  {editDraft.bindings.map((binding) => {
                    const agent = customAgentsById.get(binding.customAgentId);
                    return (
                      <button
                        key={binding.id}
                        type="button"
                        className={styles.bindingRow}
                        onClick={() => openAgentBuilder(binding.customAgentId)}
                        title={agent ? `Открыть агента ${agent.name}` : `Открыть агента ${binding.customAgentId}`}
                      >
                        <span>{agent?.name ?? `Агент ${truncateId(binding.customAgentId)}`}</span>
                        <small>{binding.enabled ? 'включен' : 'отключен'} · порядок {binding.sortOrder}</small>
                      </button>
                    );
                  })}
                </div>
              ) : (
                <p>Пока не подключен ни к одному агенту. Откройте конструктор агента, чтобы назначить скил.</p>
              )}
            </div>

            <div className={styles.metaBlock}>
              <h2>Права</h2>
              <p>Скил можно редактировать и архивировать. Изменения применятся при следующем запуске агента.</p>
            </div>

            <div className={styles.metaBlock}>
              <h2>История версий</h2>
              <div className={styles.versionList}>
                {editDraft.versions.map((version) => (
                  <div key={version.id} className={styles.versionRow}>
                    <span>v{version.versionNumber}</span>
                    <span>{validationStatusLabel(version.validationStatus)}</span>
                    <small>{formatSkillDate(version.createdAt)}</small>
                  </div>
                ))}
              </div>
            </div>

            <div className={styles.detailActions}>
              <Button type="button" variant="secondary" icon={<Archive size={16} />} loading={isBusy} onClick={handleArchive} disabled={editDraft.status === 'archived'}>
                Архив
              </Button>
              <Button type="button" variant="secondary" icon={<Copy size={16} />} loading={isBusy} onClick={handleDuplicate}>
                Дублировать
              </Button>
              <Button type="button" variant="primary" icon={<Save size={16} />} loading={isBusy} onClick={handleSaveVersion}>
                Сохранить версию
              </Button>
            </div>
          </aside>
        </div>
      </main>
    );
  };

  return (
    <div className={`${styles.page} ${isDetailRoute ? styles.pageDetail : ''}`}>
      <header className={styles.topBar}>
        <div className={styles.titleCluster}>
          <BookOpen size={17} />
          <strong>Скилы</strong>
          <span className={styles.titleCount}>{skills.length}</span>
          <span className={styles.topSubtitle}>Инструкции, которые можно подключать к агентам и использовать в чате.</span>
        </div>
        <button type="button" className={styles.newSkillButton} onClick={() => openCreate('manual')}>
          <Plus size={15} />
          Новый скил
        </button>
      </header>
      {isDetailRoute ? renderDetailPage() : renderListPage()}
      {createOpen && isDetailRoute && (
        <div className={styles.createOverlay}>
          {renderCreatePanel()}
        </div>
      )}
    </div>
  );
};

export default SkillsPage;
