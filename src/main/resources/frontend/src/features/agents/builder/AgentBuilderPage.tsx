import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ChevronsUpDown,
  Check,
  MessageSquareText,
  Mic,
  MoreHorizontal,
  Paperclip,
  Plus,
  RotateCcw,
  Send,
  Sparkles,
  Trash2,
  X,
} from 'lucide-react';
import { PageHeader } from '../../../components/containers';
import {
  Button,
  Checkbox,
  FeedbackBanner,
  Input,
  Modal,
  PageState,
  SearchInput,
  Textarea,
  platformToast,
} from '../../../components';
import { api } from '../../../api';
import type { ChatSkillMention, OllamaModel } from '../../../types';
import type { SkillRunSnapshot } from '../../skills/skillApiTypes';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { useRouter } from '../../../hooks/useRouter';
import type { CustomAgentRecord } from '../customAgents';
import { deleteCustomAgent, findCustomAgent, saveCustomAgent } from '../customAgents';
import { loadSkills, readSkills, SKILLS_CHANGED_EVENT, type SkillRecord } from '../../skills';
import styles from './AgentBuilderPage.module.css';

interface SimpleAgentDraft {
  name: string;
  description: string;
  prompt: string;
  modelName: string;
  skillIds: string[];
  updatedAt: string;
}

interface BuilderDisplaySettings {
  fullWidth: boolean;
  markdownFormat: boolean;
  largeText: boolean;
}

interface TestMessage {
  id: string;
  role: 'user' | 'agent';
  text: string;
  createdAt: string;
  status?: 'normal' | 'error';
  skillsUsed?: ChatSkillMention[];
  skillRunSnapshots?: SkillRunSnapshot[];
  runId?: string;
}

type DraftField = 'name' | 'description' | 'prompt' | 'modelName';
type DisplaySettingKey = keyof BuilderDisplaySettings;

const DISPLAY_SETTINGS_STORAGE_KEY = 'agents.simpleBuilder.display.v1';
const NAME_MAX_LENGTH = 80;
const DESCRIPTION_MAX_LENGTH = 180;
const PROMPT_MAX_LENGTH = 20000;
const MODEL_NAME_MAX_LENGTH = 120;
const TEST_TASK_MAX_LENGTH = 2000;
const GUIDE_MAX_LENGTH = 600;
const PROMPT_PLACEHOLDER = "Напишите инструкции или '/' для инструментов и дополнительных действий...";
const GUIDE_PLACEHOLDER = 'Опишите, как пользователю лучше подготовить задачу для этого агента...';
const PROMPT_TEMPLATE = [
  '## Цель',
  'Измените этот текст, чтобы описать, как должен работать агент...',
  '',
  '## Инструменты',
  "Введите '/', чтобы упомянуть инструменты в инструкциях.",
  '',
  '> Также можно добавить комментарии вроде этого. Они не отправляются агенту.',
  '',
  '## Правила',
  '> Если агент работает не так, как нужно, направляйте его через промпт.',
  '',
  '- Всегда отвечай с использованием Markdown-разметки.',
  '- Убедись, что всегда...',
  '- Убедись, что никогда...',
].join('\n');

const displayOptions: Array<{ key: DisplaySettingKey; label: string }> = [
  { key: 'fullWidth', label: 'Полная ширина' },
  { key: 'markdownFormat', label: 'Markdown-разметка' },
  { key: 'largeText', label: 'Крупный текст' },
];

const fieldLimits: Record<DraftField, number> = {
  name: NAME_MAX_LENGTH,
  description: DESCRIPTION_MAX_LENGTH,
  prompt: PROMPT_MAX_LENGTH,
  modelName: MODEL_NAME_MAX_LENGTH,
};

const limitField = (key: DraftField, value: string) => value.slice(0, fieldLimits[key]);

const normalizeEditableText = (value: string) => {
  const normalized = value.replace(/\r\n/g, '\n').replace(/\u00a0/g, ' ');
  return normalized.trim().length === 0 ? '' : normalized;
};

const readEditableText = (element: HTMLElement) => normalizeEditableText(element.innerText || element.textContent || '');

const normalizeBlockText = (value: string | null | undefined) =>
  normalizeEditableText(value || '')
    .replace(/\n+/g, ' ')
    .replace(/[ \t]+/g, ' ')
    .trim();

const escapeHtml = (value: string) =>
  value
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');

const renderMarkdownToEditableHtml = (value: string) => {
  const lines = value.replace(/\r\n/g, '\n').split('\n');
  let html = '';
  let listType: 'ul' | 'ol' | null = null;

  const closeList = () => {
    if (!listType) {
      return;
    }
    html += `</${listType}>`;
    listType = null;
  };

  const openList = (nextType: 'ul' | 'ol') => {
    if (listType === nextType) {
      return;
    }
    closeList();
    html += `<${nextType}>`;
    listType = nextType;
  };

  lines.forEach((line) => {
    const trimmed = line.trim();

    if (!trimmed) {
      closeList();
      return;
    }

    const heading = trimmed.match(/^(#{1,3})\s+(.+)$/);
    if (heading) {
      closeList();
      const level = heading[1].length;
      html += `<h${level}>${escapeHtml(heading[2])}</h${level}>`;
      return;
    }

    if (/^(-{3,}|\*{3,}|_{3,})$/.test(trimmed)) {
      closeList();
      html += '<hr>';
      return;
    }

    const blockquote = line.match(/^\s*>\s?(.*)$/);
    if (blockquote) {
      closeList();
      html += `<blockquote>${escapeHtml(blockquote[1])}</blockquote>`;
      return;
    }

    const unordered = line.match(/^\s*[-*]\s+(.+)$/);
    if (unordered) {
      openList('ul');
      html += `<li>${escapeHtml(unordered[1])}</li>`;
      return;
    }

    const ordered = line.match(/^\s*\d+\.\s+(.+)$/);
    if (ordered) {
      openList('ol');
      html += `<li>${escapeHtml(ordered[1])}</li>`;
      return;
    }

    closeList();
    html += `<p>${escapeHtml(line)}</p>`;
  });

  closeList();
  return html;
};

const readMarkdownFromEditable = (element: HTMLElement) => {
  const lines: string[] = [];

  const pushLine = (line: string) => {
    lines.push(normalizeEditableText(line));
  };

  Array.from(element.childNodes).forEach((node) => {
    if (node.nodeType === Node.TEXT_NODE) {
      const text = normalizeEditableText(node.textContent || '');
      if (text) {
        pushLine(text);
      }
      return;
    }

    if (!(node instanceof HTMLElement)) {
      return;
    }

    const tagName = node.tagName.toLowerCase();

    if (/^h[1-6]$/.test(tagName)) {
      const level = Number(tagName.slice(1));
      pushLine(`${'#'.repeat(Math.min(level, 6))} ${normalizeBlockText(node.textContent)}`.trim());
      return;
    }

    if (tagName === 'ul' || tagName === 'ol') {
      Array.from(node.children).forEach((child, index) => {
        if (!(child instanceof HTMLElement) || child.tagName.toLowerCase() !== 'li') {
          return;
        }
        const marker = tagName === 'ol' ? `${index + 1}.` : '-';
        pushLine(`${marker} ${normalizeBlockText(child.textContent)}`.trim());
      });
      return;
    }

    if (tagName === 'hr') {
      pushLine('---');
      return;
    }

    if (tagName === 'blockquote') {
      pushLine(`> ${normalizeBlockText(node.textContent)}`.trim());
      return;
    }

    if (tagName === 'br') {
      pushLine('');
      return;
    }

    pushLine(normalizeBlockText(node.textContent));
  });

  return normalizeEditableText(lines.join('\n'));
};

const readPromptEditorValue = (element: HTMLElement, markdownFormat: boolean) =>
  markdownFormat ? readMarkdownFromEditable(element) : readEditableText(element);

const writePromptEditorValue = (element: HTMLElement, value: string, markdownFormat: boolean) => {
  if (markdownFormat) {
    element.innerHTML = value.length === 0 ? '' : renderMarkdownToEditableHtml(value);
    return;
  }
  element.innerText = value;
};

const formatModelSize = (size: number | null | undefined) => {
  if (!size || size <= 0) {
    return '';
  }
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let value = size;
  let unitIndex = 0;
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024;
    unitIndex += 1;
  }
  return `${value >= 10 ? value.toFixed(0) : value.toFixed(1)} ${units[unitIndex]}`;
};

const getModelName = (model: OllamaModel) => model.name || model.model;

const getModelDescription = (model: OllamaModel) => {
  const details = model.details;
  return [
    details?.parameter_size,
    details?.quantization_level,
    formatModelSize(model.size),
  ].filter(Boolean).join(' · ');
};

const matchesModelSearch = (model: OllamaModel, query: string) => {
  const normalizedQuery = query.trim().toLowerCase();
  if (!normalizedQuery) {
    return true;
  }
  const details = model.details;
  return [
    model.name,
    model.model,
    details?.family,
    ...(details?.families ?? []),
    details?.parameter_size,
    details?.quantization_level,
  ]
    .filter(Boolean)
    .some((value) => String(value).toLowerCase().includes(normalizedQuery));
};

const placeCaretAtEnd = (element: HTMLElement) => {
  const selection = window.getSelection();
  if (!selection) {
    return;
  }
  const range = document.createRange();
  range.selectNodeContents(element);
  range.collapse(false);
  selection.removeAllRanges();
  selection.addRange(range);
};

const createTestMessageId = () => {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `test-message-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
};

const getAgentName = (draft: SimpleAgentDraft) => draft.name.trim() || 'Без названия';

const getRuntimeErrorMessage = (error: unknown) => {
  if (error instanceof Error && error.message.trim()) {
    return error.message.trim();
  }
  return 'Неизвестная ошибка рантайма.';
};

const skillStatusLabel = (status: SkillRecord['status']) => {
  if (status === 'active') {
    return 'активен';
  }
  if (status === 'disabled') {
    return 'отключен';
  }
  return 'архив';
};

const skillValidationStatusLabel = (status: SkillRecord['validationStatus']) => {
  if (status === 'valid') {
    return 'валиден';
  }
  if (status === 'invalid') {
    return 'ошибка';
  }
  return 'предупреждение';
};

const isSkillAvailable = (skill: SkillRecord) =>
  skill.status === 'active' && skill.validationStatus !== 'invalid';

const defaultDraft = (): SimpleAgentDraft => ({
  name: '',
  description: '',
  prompt: '',
  modelName: '',
  skillIds: [],
  updatedAt: new Date().toISOString(),
});

const draftFromCustomAgent = (agent: CustomAgentRecord): SimpleAgentDraft => ({
  name: agent.name,
  description: agent.description,
  prompt: agent.prompt,
  modelName: limitField('modelName', agent.modelName ?? ''),
  skillIds: Array.isArray(agent.skillIds) ? agent.skillIds : [],
  updatedAt: agent.updatedAt,
});

const normalizeDraft = (value: Partial<SimpleAgentDraft> | null | undefined): SimpleAgentDraft => {
  const fallback = defaultDraft();
  return {
    name: limitField('name', typeof value?.name === 'string' ? value.name : fallback.name),
    description: limitField('description', typeof value?.description === 'string' ? value.description : fallback.description),
    prompt: limitField('prompt', typeof value?.prompt === 'string' ? value.prompt : fallback.prompt),
    modelName: limitField('modelName', typeof value?.modelName === 'string' ? value.modelName.trim() : fallback.modelName),
    skillIds: Array.isArray(value?.skillIds) ? value.skillIds.filter((id): id is string => typeof id === 'string') : fallback.skillIds,
    updatedAt: typeof value?.updatedAt === 'string' ? value.updatedAt : fallback.updatedAt,
  };
};

const getEditingAgentId = (pathname: string) => {
  const match = pathname.match(/^\/agents\/builder\/([^/]+)$/);
  return match ? decodeURIComponent(match[1]) : null;
};

const readDraftForAgentId = (agentId: string | null): SimpleAgentDraft => {
  if (!agentId) {
    return defaultDraft();
  }

  const agent = findCustomAgent(agentId);
  return agent ? draftFromCustomAgent(agent) : defaultDraft();
};

const defaultDisplaySettings = (): BuilderDisplaySettings => ({
  fullWidth: false,
  markdownFormat: true,
  largeText: false,
});

const normalizeDisplaySettings = (value: Partial<BuilderDisplaySettings> | null | undefined): BuilderDisplaySettings => ({
  ...defaultDisplaySettings(),
  fullWidth: Boolean(value?.fullWidth),
  markdownFormat: typeof value?.markdownFormat === 'boolean' ? value.markdownFormat : true,
  largeText: Boolean(value?.largeText),
});

const readDisplaySettings = (): BuilderDisplaySettings => {
  if (typeof window === 'undefined') {
    return defaultDisplaySettings();
  }
  try {
    return normalizeDisplaySettings(JSON.parse(window.localStorage.getItem(DISPLAY_SETTINGS_STORAGE_KEY) || 'null'));
  } catch {
    return defaultDisplaySettings();
  }
};

export const AgentBuilderPage: React.FC = () => {
  const { pathname, navigate } = useRouter();
  const editingAgentId = getEditingAgentId(pathname);
  const [savedDraft, setSavedDraft] = useState<SimpleAgentDraft>(() => readDraftForAgentId(editingAgentId));
  const [draft, setDraft] = useState<SimpleAgentDraft>(() => savedDraft);
  const [displaySettings, setDisplaySettings] = useState<BuilderDisplaySettings>(() => readDisplaySettings());
  const [isOptionsMenuOpen, setIsOptionsMenuOpen] = useState(false);
  const [isModelDialogOpen, setIsModelDialogOpen] = useState(false);
  const [confirmation, setConfirmation] = useState<'close' | 'delete' | null>(null);
  const [modelSearch, setModelSearch] = useState('');
  const [modelLoadAttempt, setModelLoadAttempt] = useState(0);
  const [availableModels, setAvailableModels] = useState<OllamaModel[]>([]);
  const [isModelsLoading, setIsModelsLoading] = useState(false);
  const [modelsError, setModelsError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [isDeleting, setIsDeleting] = useState(false);
  const [isTestMode, setIsTestMode] = useState(false);
  const [testTask, setTestTask] = useState('');
  const [testMessages, setTestMessages] = useState<TestMessage[]>([]);
  const [isTestRunning, setIsTestRunning] = useState(false);
  const [testGuide, setTestGuide] = useState('');
  const [guideDraft, setGuideDraft] = useState('');
  const [isGuideEditing, setIsGuideEditing] = useState(false);
  const [isUsageNoticeVisible, setIsUsageNoticeVisible] = useState(true);
  const [availableSkills, setAvailableSkills] = useState<SkillRecord[]>(() => readSkills());
  const [isSkillPickerOpen, setIsSkillPickerOpen] = useState(false);
  const promptEditorRef = useRef<HTMLDivElement | null>(null);
  const optionsContainerRef = useRef<HTMLDivElement | null>(null);
  const optionsMenuRef = useRef<HTMLDivElement | null>(null);
  const setTitle = usePageTitleStore((state) => state.setTitle);

  useEffect(() => {
    const nextDraft = readDraftForAgentId(editingAgentId);
    setSavedDraft(nextDraft);
    setDraft(nextDraft);
    setIsOptionsMenuOpen(false);
    setIsModelDialogOpen(false);
    setModelSearch('');
    setModelLoadAttempt(0);
    setIsSaving(false);
    setIsDeleting(false);
    setIsTestMode(false);
    setTestTask('');
    setTestMessages([]);
    setIsTestRunning(false);
    setTestGuide('');
    setGuideDraft('');
    setIsGuideEditing(false);
    setIsUsageNoticeVisible(true);
    setIsSkillPickerOpen(false);
  }, [editingAgentId]);

  useEffect(() => {
    setTitle('Конструктор агента');
    return () => setTitle(null);
  }, [setTitle]);

  useEffect(() => {
    window.localStorage.setItem(DISPLAY_SETTINGS_STORAGE_KEY, JSON.stringify(normalizeDisplaySettings(displaySettings)));
  }, [displaySettings]);

  useEffect(() => {
    const refreshSkills = () => {
      setAvailableSkills(readSkills());
      void loadSkills()
        .then(setAvailableSkills)
        .catch((error) => console.warn('Не удалось загрузить навыки:', error));
    };
    void loadSkills()
      .then(setAvailableSkills)
      .catch((error) => console.warn('Не удалось загрузить навыки:', error));
    window.addEventListener(SKILLS_CHANGED_EVENT, refreshSkills);
    window.addEventListener('storage', refreshSkills);
    return () => {
      window.removeEventListener(SKILLS_CHANGED_EVENT, refreshSkills);
      window.removeEventListener('storage', refreshSkills);
    };
  }, []);

  useEffect(() => {
    const editor = promptEditorRef.current;
    if (
      !editor ||
      (document.activeElement === editor && readPromptEditorValue(editor, displaySettings.markdownFormat) === draft.prompt)
    ) {
      return;
    }
    writePromptEditorValue(editor, draft.prompt, displaySettings.markdownFormat);
  }, [displaySettings.markdownFormat, draft.prompt]);

  useEffect(() => {
    if (!isOptionsMenuOpen) {
      return undefined;
    }

    const focusFrame = window.requestAnimationFrame(() => {
      optionsMenuRef.current
        ?.querySelector<HTMLButtonElement>('[role^="menuitem"]:not(:disabled)')
        ?.focus({ preventScroll: true });
    });

    const handlePointerDown = (event: MouseEvent) => {
      const target = event.target;
      if (!(target instanceof Node)) {
        return;
      }
      if (optionsContainerRef.current?.contains(target) || optionsMenuRef.current?.contains(target)) {
        return;
      }
      setIsOptionsMenuOpen(false);
    };

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setIsOptionsMenuOpen(false);
        optionsContainerRef.current
          ?.querySelector<HTMLButtonElement>('[aria-haspopup="menu"]')
          ?.focus({ preventScroll: true });
      }
    };

    document.addEventListener('mousedown', handlePointerDown);
    document.addEventListener('keydown', handleKeyDown);
    return () => {
      window.cancelAnimationFrame(focusFrame);
      document.removeEventListener('mousedown', handlePointerDown);
      document.removeEventListener('keydown', handleKeyDown);
    };
  }, [isOptionsMenuOpen]);

  useEffect(() => {
    if (!isSkillPickerOpen && !isTestMode && !isGuideEditing) {
      return undefined;
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || isModelDialogOpen || isOptionsMenuOpen) {
        return;
      }

      if (isGuideEditing) {
        event.preventDefault();
        setGuideDraft(testGuide);
        setIsGuideEditing(false);
        return;
      }

      if (isSkillPickerOpen) {
        event.preventDefault();
        setIsSkillPickerOpen(false);
        return;
      }

      if (isTestMode && !isTestRunning) {
        event.preventDefault();
        setIsTestMode(false);
        setIsGuideEditing(false);
      }
    };

    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [
    isGuideEditing,
    isModelDialogOpen,
    isOptionsMenuOpen,
    isSkillPickerOpen,
    isTestMode,
    isTestRunning,
    testGuide,
  ]);

  useEffect(() => {
    if (!isModelDialogOpen) {
      return undefined;
    }

    let isActive = true;
    setIsModelsLoading(true);
    setModelsError(null);

    api.getModels()
      .then((models) => {
        if (!isActive) {
          return;
        }
        setAvailableModels(Array.isArray(models) ? models : []);
      })
      .catch((error) => {
        if (!isActive) {
          return;
        }
        setAvailableModels([]);
        setModelsError(getRuntimeErrorMessage(error));
      })
      .finally(() => {
        if (isActive) {
          setIsModelsLoading(false);
        }
      });

    return () => {
      isActive = false;
    };
  }, [isModelDialogOpen, modelLoadAttempt]);

  const updateDraft = (key: DraftField, value: string) => {
    setDraft((current) => ({
      ...current,
      [key]: limitField(key, value),
    }));
  };

  const toggleSkill = (skillId: string) => {
    setDraft((current) => {
      const hasSkill = current.skillIds.includes(skillId);
      const skill = availableSkills.find((candidate) => candidate.id === skillId);
      if (!hasSkill && skill && !isSkillAvailable(skill)) {
        return current;
      }
      return {
        ...current,
        skillIds: hasSkill
          ? current.skillIds.filter((id) => id !== skillId)
          : [...current.skillIds, skillId],
      };
    });
  };

  const removeSkill = (skillId: string) => {
    setDraft((current) => ({
      ...current,
      skillIds: current.skillIds.filter((id) => id !== skillId),
    }));
  };

  const openSkillDetail = (skillId: string) => {
    navigate(`/skills/${encodeURIComponent(skillId)}`);
  };

  const openModelDialog = () => {
    setIsModelDialogOpen(true);
    setIsOptionsMenuOpen(false);
  };

  const selectModel = (modelName: string) => {
    updateDraft('modelName', modelName.trim());
    setIsModelDialogOpen(false);
    setModelSearch('');
  };

  const selectedSkillSet = useMemo(() => new Set(draft.skillIds), [draft.skillIds]);
  const selectedSkills = useMemo(
    () => draft.skillIds
      .map((skillId) => availableSkills.find((skill) => skill.id === skillId))
      .filter((skill): skill is SkillRecord => Boolean(skill)),
    [availableSkills, draft.skillIds]
  );
  const areSkillIdsEqual = draft.skillIds.length === savedDraft.skillIds.length
    && draft.skillIds.every((skillId, index) => savedDraft.skillIds[index] === skillId);

  const isDraftDirty =
    draft.name !== savedDraft.name ||
    draft.description !== savedDraft.description ||
    draft.prompt !== savedDraft.prompt ||
    draft.modelName !== savedDraft.modelName ||
    !areSkillIdsEqual;

  const handleCloseBuilder = () => {
    if (isDraftDirty) {
      setConfirmation('close');
      return;
    }
    setIsOptionsMenuOpen(false);
    navigate('/agents');
  };

  const closeBuilderWithoutSaving = () => {
    setConfirmation(null);
    setIsOptionsMenuOpen(false);
    navigate('/agents');
  };

  const handleSave = async () => {
    if (isSaving) {
      return;
    }

    setIsSaving(true);
    const nextDraft = normalizeDraft({
      ...draft,
      updatedAt: new Date().toISOString(),
    });
    try {
      const savedAgent = saveCustomAgent({
        id: editingAgentId ?? undefined,
        name: nextDraft.name,
        description: nextDraft.description,
        prompt: nextDraft.prompt,
        modelName: nextDraft.modelName,
        skillIds: nextDraft.skillIds,
      });
      const savedAgentDraft = draftFromCustomAgent(savedAgent);
      setDraft(savedAgentDraft);
      setSavedDraft(savedAgentDraft);
      setIsOptionsMenuOpen(false);

      try {
        await api.updateCustomAgentSkillBindings(savedAgent.id, {
          skills: nextDraft.skillIds.map((skillId) => ({ skillId, enabled: true })),
        });
        platformToast.success('Агент сохранён');
      } catch (error) {
        console.warn('Не удалось сохранить привязки навыков кастомного агента:', error);
        platformToast.warning('Агент сохранён локально', {
          body: 'Привязки скилов не синхронизированы. Повторите сохранение после восстановления связи.',
        });
      }

      if (!editingAgentId) {
        navigate(`/agents/builder/${encodeURIComponent(savedAgent.id)}`);
      }
    } catch (error) {
      platformToast.error('Не удалось сохранить агента', {
        body: getRuntimeErrorMessage(error),
      });
    } finally {
      setIsSaving(false);
    }
  };

  const handleDelete = () => {
    if (!editingAgentId) {
      return;
    }
    setConfirmation('delete');
    setIsOptionsMenuOpen(false);
  };

  const confirmDelete = () => {
    if (!editingAgentId || isDeleting) return;
    setIsDeleting(true);
    try {
      deleteCustomAgent(editingAgentId);
      setConfirmation(null);
      setIsOptionsMenuOpen(false);
      platformToast.success('Агент удалён');
      navigate('/agents');
    } catch (error) {
      platformToast.error('Не удалось удалить агента', {
        body: getRuntimeErrorMessage(error),
      });
      setIsDeleting(false);
    }
  };

  const handleApplyPromptTemplate = () => {
    setDisplaySettings((current) => ({
      ...current,
      markdownFormat: true,
    }));
    updateDraft('prompt', PROMPT_TEMPLATE);
    setIsOptionsMenuOpen(false);
  };

  const handlePromptInput = (event: React.FormEvent<HTMLDivElement>) => {
    const editor = event.currentTarget;
    let nextValue = readPromptEditorValue(editor, displaySettings.markdownFormat);
    if (nextValue.length > PROMPT_MAX_LENGTH) {
      nextValue = limitField('prompt', nextValue);
      writePromptEditorValue(editor, nextValue, displaySettings.markdownFormat);
      placeCaretAtEnd(editor);
    }
    updateDraft('prompt', nextValue);
  };

  const handlePromptPaste = (event: React.ClipboardEvent<HTMLDivElement>) => {
    event.preventDefault();
    const editor = event.currentTarget;
    const selectedLength = window.getSelection()?.toString().length ?? 0;
    const currentLength = readPromptEditorValue(editor, displaySettings.markdownFormat).length;
    const remaining = Math.max(0, PROMPT_MAX_LENGTH - currentLength + selectedLength);
    const plainText = event.clipboardData.getData('text/plain').slice(0, remaining);

    document.execCommand('insertText', false, plainText);
    requestAnimationFrame(() => {
      updateDraft('prompt', readPromptEditorValue(editor, displaySettings.markdownFormat));
    });
  };

  const toggleDisplaySetting = (key: DisplaySettingKey) => {
    setDisplaySettings((current) => ({
      ...current,
      [key]: !current[key],
    }));
  };

  const handleOpenTestMode = () => {
    setIsTestMode(true);
    setIsOptionsMenuOpen(false);
  };

  const handleCloseTestMode = () => {
    setIsTestMode(false);
    setIsGuideEditing(false);
  };

  const updateTestTask = (value: string) => {
    setTestTask(value.slice(0, TEST_TASK_MAX_LENGTH));
  };

  const appendTestMessage = (message: Omit<TestMessage, 'id' | 'createdAt'>) => {
    setTestMessages((current) => [
      ...current,
      {
        ...message,
        id: createTestMessageId(),
        createdAt: new Date().toISOString(),
        status: message.status ?? 'normal',
      },
    ]);
  };

  const toRuntimeHistory = (messages: TestMessage[]) =>
    messages.slice(-12).map((message) => ({
      role: message.role,
      text: message.text,
    }));

  const handleSendTest = async (sourceDraft: SimpleAgentDraft) => {
    const task = testTask.trim();
    if (!task || isTestRunning) {
      return;
    }

    const history = toRuntimeHistory(testMessages);

    appendTestMessage({
      role: 'user',
      text: task,
    });
    updateTestTask('');
    setIsTestRunning(true);

    try {
      const response = await api.testCustomAgent({
        agentId: editingAgentId ?? undefined,
        name: getAgentName(sourceDraft),
        description: sourceDraft.description,
        prompt: sourceDraft.prompt,
        guide: testGuide,
        task,
        history,
        skillIds: sourceDraft.skillIds,
        modelName: sourceDraft.modelName || undefined,
      });

      appendTestMessage({
        role: 'agent',
        text: response.answer,
        skillsUsed: response.skillsUsed ?? [],
        skillRunSnapshots: response.skillRunSnapshots ?? [],
        runId: response.runId,
      });
    } catch (error) {
      appendTestMessage({
        role: 'agent',
        status: 'error',
        text: `Не удалось запустить локальную модель.\n\n${getRuntimeErrorMessage(error)}`,
      });
    } finally {
      setIsTestRunning(false);
    }
  };

  const handleTestInputKeyDown = (
    event: React.KeyboardEvent<HTMLTextAreaElement>,
    sourceDraft: SimpleAgentDraft
  ) => {
    if (event.key !== 'Enter' || event.shiftKey) {
      return;
    }
    event.preventDefault();
    handleSendTest(sourceDraft);
  };

  const handleStartNewTask = () => {
    setTestTask('');
    setTestMessages([]);
  };

  const handleStartGuideEditing = () => {
    setGuideDraft(testGuide);
    setIsGuideEditing(true);
  };

  const handleCancelGuideEditing = () => {
    setGuideDraft(testGuide);
    setIsGuideEditing(false);
  };

  const handleSaveGuide = () => {
    setTestGuide(guideDraft.trim().slice(0, GUIDE_MAX_LENGTH));
    setIsGuideEditing(false);
  };

  const editorShellClassName = [
    styles.editorShell,
    displaySettings.fullWidth ? styles.editorShellFullWidth : '',
    isTestMode ? styles.editorShellTesting : '',
  ]
    .filter(Boolean)
    .join(' ');

  const workspaceClassName = [
    styles.workspace,
    isTestMode ? styles.workspaceTesting : '',
  ]
    .filter(Boolean)
    .join(' ');

  const promptEditorClassName = [
    styles.promptEditor,
    displaySettings.largeText ? styles.promptEditorLarge : '',
  ]
    .filter(Boolean)
    .join(' ');

  const isPromptTemplateApplied = normalizeEditableText(draft.prompt) === normalizeEditableText(PROMPT_TEMPLATE);
  const hasAnyTestMessages = testMessages.length > 0;
  const hasAnyTestTasks = Boolean(testTask.trim());
  const selectedModelName = draft.modelName.trim();
  const selectedModelLabel = selectedModelName || 'Авто';
  const filteredModels = useMemo(
    () => availableModels.filter((model) => matchesModelSearch(model, modelSearch)),
    [availableModels, modelSearch]
  );
  const isSelectedModelMissing = Boolean(
    selectedModelName && !availableModels.some((model) => getModelName(model) === selectedModelName)
  );

  const renderGuideBlock = () => {
    if (isGuideEditing) {
      return (
        <div className={styles.guideEditor}>
          <Textarea
            aria-label="Инструкция по использованию агента"
            value={guideDraft}
            onChange={(event) => setGuideDraft(event.target.value.slice(0, GUIDE_MAX_LENGTH))}
            placeholder={GUIDE_PLACEHOLDER}
            className={styles.guideTextarea}
            data-testid="agent-builder-test-guide-input"
          />
          <div className={styles.guideActions}>
            <Button type="button" appearance="subtle" size="small" onClick={handleCancelGuideEditing}>
              Закрыть
            </Button>
            <Button type="button" appearance="secondary" size="small" onClick={handleSaveGuide}>
              Готово
            </Button>
          </div>
        </div>
      );
    }

    return (
      <div className={styles.guideBlock}>
        <Button
          type="button"
          appearance="transparent"
          className={styles.guideLink}
          onClick={handleStartGuideEditing}
          data-testid="agent-builder-test-guide"
        >
          Добавить инструкцию по использованию агента
        </Button>
        <p className={styles.guideText}>
          {testGuide || 'Показывается пользователю перед началом задачи и помогает понять, как пользоваться агентом.'}
        </p>
      </div>
    );
  };

  const renderComposer = (sourceDraft: SimpleAgentDraft) => {
    const isSendDisabled = testTask.trim().length === 0 || isTestRunning;

    return (
      <div className={styles.testComposer}>
        {isUsageNoticeVisible && (
          <FeedbackBanner
            className={styles.usageNotice}
            tone="info"
            title="Тестовые запуски используют локальную модель"
            body="Запрос выполняется через backend runtime и не сохраняется в истории запусков."
            dismissLabel="Скрыть уведомление о тестовом запуске"
            onDismiss={() => setIsUsageNoticeVisible(false)}
          />
        )}

        <div className={styles.composerBox}>
          <Textarea
            aria-label="Тестовая задача для агента"
            value={testTask}
            onChange={(event) => updateTestTask(event.target.value)}
            onKeyDown={(event) => handleTestInputKeyDown(event, sourceDraft)}
            placeholder={`Опишите задачу для агента ${getAgentName(sourceDraft)}`}
            className={styles.testInput}
            data-testid="agent-builder-test-input"
          />
          <div className={styles.composerActions}>
            <Button
              type="button"
              appearance="subtle"
              className={styles.iconAction}
              aria-label="Прикрепить файл — функция пока недоступна"
              title="Функция пока недоступна"
              icon={<Paperclip size={16} />}
              iconOnly
              disabled
            />
            <div className={styles.composerSpacer} />
            <Button
              type="button"
              appearance="subtle"
              className={styles.iconAction}
              aria-label="Голосовой ввод — функция пока недоступна"
              title="Функция пока недоступна"
              icon={<Mic size={16} />}
              iconOnly
              disabled
            />
            <Button
              type="button"
              appearance="primary"
              className={styles.sendButton}
              disabled={isSendDisabled}
              loading={isTestRunning}
              onClick={() => handleSendTest(sourceDraft)}
              aria-label="Отправить тестовую задачу"
              data-testid="agent-builder-test-send"
              icon={<Send size={16} />}
              iconOnly
            />
          </div>
        </div>

        <div className={styles.composerFooter}>
          {isTestRunning ? (
            <span className={styles.runtimeStatus}>Локальная модель отвечает...</span>
          ) : (
            <Button type="button" appearance="transparent" className={styles.helpLink} onClick={handleStartGuideEditing}>
              Помощь
            </Button>
          )}
          <Button
            type="button"
            appearance="secondary"
            className={styles.newTaskButton}
            onClick={handleStartNewTask}
            disabled={isTestRunning || (!hasAnyTestMessages && !hasAnyTestTasks)}
            data-testid="agent-builder-test-new-task"
            icon={<RotateCcw size={14} />}
          >
            Новая задача
          </Button>
        </div>
      </div>
    );
  };

  const renderMessages = () => {
    if (testMessages.length === 0) {
      return null;
    }

    return (
      <div className={styles.testMessages} aria-live="polite">
        {testMessages.map((message) => (
          <article
            key={message.id}
            className={[
              styles.testMessage,
              message.role === 'user' ? styles.testMessageUser : styles.testMessageAgent,
              message.status === 'error' ? styles.testMessageError : '',
            ].filter(Boolean).join(' ')}
            data-testid="agent-builder-test-message"
          >
            <span className={styles.messageRole}>{message.role === 'user' ? 'Вы' : getAgentName(draft)}</span>
            <p>{message.text}</p>
            {message.role === 'agent' && (message.runId || message.skillsUsed?.length || message.skillRunSnapshots?.length) && (
              <div className={styles.messageSkills} aria-label="Примененные скилы">
                {message.runId && <span className={styles.messageRunId}>запуск {message.runId}</span>}
                {(message.skillsUsed?.length ? message.skillsUsed : []).map((skill) => (
                  <span key={`${message.id}-${skill.id}-${skill.versionId || skill.version || 'current'}`} className={styles.messageSkillPill}>
                    {skill.name}
                    {skill.version ? ` v${skill.version}` : ''}
                    {skill.versionId ? ` (${skill.versionId.slice(0, 8)})` : ''}
                  </span>
                ))}
                {!message.skillsUsed?.length && message.skillRunSnapshots?.map((snapshot) => (
                  <span key={snapshot.id} className={styles.messageSkillPill}>
                    {snapshot.skillId.slice(0, 8)} v{snapshot.skillVersionId.slice(0, 8)}
                  </span>
                ))}
              </div>
            )}
          </article>
        ))}
      </div>
    );
  };

  const renderTestEmptyState = (sourceDraft: SimpleAgentDraft) => (
    <div className={styles.testEmptyState}>
      <div className={styles.agentMark} aria-hidden="true">
        <MessageSquareText size={26} />
      </div>
      <h2>{getAgentName(sourceDraft)}</h2>
      <p>Отправьте тестовую задачу этому агенту.</p>
      {renderGuideBlock()}
    </div>
  );

  const renderTestColumn = (sourceDraft: SimpleAgentDraft) => (
    <div className={styles.testColumn}>
      <div className={styles.testColumnBody}>
        {testMessages.length > 0 ? renderMessages() : renderTestEmptyState(sourceDraft)}
      </div>
      {renderComposer(sourceDraft)}
    </div>
  );

  const renderTestPanel = () => (
    <section className={styles.testPanel} aria-label="Тест агента" data-testid="agent-builder-test-panel">
      <header className={styles.testPanelHeader}>
        <Button
          type="button"
          appearance="subtle"
          className={styles.closeTestButton}
          onClick={handleCloseTestMode}
          aria-label="Закрыть тест агента"
          icon={<X size={16} />}
          iconOnly
        />
        <p>Тестовые запуски не сохраняются</p>
      </header>

      {renderTestColumn(draft)}
    </section>
  );

  const renderModelOption = (model: OllamaModel) => {
    const modelName = getModelName(model);
    const isSelected = selectedModelName === modelName;
    const description = getModelDescription(model);

    return (
      <Button
        key={modelName}
        type="button"
        appearance="transparent"
        className={`${styles.modelOption} ${isSelected ? styles.modelOptionSelected : ''}`}
        onClick={() => selectModel(modelName)}
        role="option"
        aria-selected={isSelected}
        data-testid="agent-builder-model-option"
        data-model-name={modelName}
      >
        <span className={styles.modelOptionMain}>
          <span className={styles.modelOptionTitle}>{modelName}</span>
          <span className={styles.modelOptionProvider}>Ollama</span>
        </span>
        <span className={styles.modelOptionMeta}>
          {description || 'Локальная модель'}
        </span>
        {isSelected && <span className={styles.modelOptionState}>Выбрана</span>}
      </Button>
    );
  };

  const renderModelDialog = () => {
    if (!isModelDialogOpen) {
      return null;
    }

    return (
      <Modal
        isOpen
        title="Выбор модели"
        maxWidth="720px"
        onClose={() => setIsModelDialogOpen(false)}
        footer={<Button type="button" appearance="secondary" onClick={() => setIsModelDialogOpen(false)}>Закрыть</Button>}
      >
        <div data-testid="agent-builder-model-dialog">
          <p>Модель будет использоваться для тестовых запусков этого агента.</p>

          <SearchInput
            wrapperClassName={styles.modelSearch}
            value={modelSearch}
            onChange={setModelSearch}
            placeholder="Поиск моделей..."
            aria-label="Поиск моделей"
            data-testid="agent-builder-model-search"
            autoFocus
          />

          <div className={styles.modelList}>
            {isModelsLoading ? (
              <PageState
                className={styles.modelDialogState}
                kind="loading"
                variant="compact"
                title="Загружаем модели…"
              />
            ) : modelsError ? (
              <PageState
                className={styles.modelDialogState}
                kind="error"
                variant="compact"
                title="Не удалось загрузить модели"
                description={modelsError}
                onRetry={() => setModelLoadAttempt((attempt) => attempt + 1)}
              />
            ) : (
              <>
                <div className={styles.modelOptions} role="listbox" aria-label="Доступные модели">
                  <Button
                    type="button"
                    appearance="transparent"
                    className={`${styles.modelOption} ${!selectedModelName ? styles.modelOptionSelected : ''}`}
                    onClick={() => selectModel('')}
                    role="option"
                    aria-selected={!selectedModelName}
                    data-testid="agent-builder-model-option-auto"
                  >
                    <span className={styles.modelOptionMain}>
                      <span className={styles.modelOptionTitle}>Авто</span>
                      <span className={styles.modelOptionProvider}>Серверный маршрутизатор</span>
                    </span>
                    <span className={styles.modelOptionMeta}>Система выберет локальную модель по настройкам.</span>
                    {!selectedModelName && <span className={styles.modelOptionState}>Выбрана</span>}
                  </Button>

                  {isSelectedModelMissing && (
                    <Button
                      type="button"
                      appearance="transparent"
                      className={`${styles.modelOption} ${styles.modelOptionSelected}`}
                      onClick={() => selectModel(selectedModelName)}
                      role="option"
                      aria-selected="true"
                      data-testid="agent-builder-model-option-missing"
                    >
                      <span className={styles.modelOptionMain}>
                        <span className={styles.modelOptionTitle}>{selectedModelName}</span>
                        <span className={styles.modelOptionProvider}>Не найдена локально</span>
                      </span>
                      <span className={styles.modelOptionMeta}>Модель сохранена в агенте, но сейчас не пришла из Ollama.</span>
                      <span className={styles.modelOptionState}>Выбрана</span>
                    </Button>
                  )}

                  {filteredModels.map(renderModelOption)}
                </div>

                {filteredModels.length === 0 && (
                  <PageState
                    className={styles.modelDialogState}
                    kind="empty"
                    variant="compact"
                    title={modelSearch.trim() ? 'Модели не найдены' : 'Локальные модели не найдены'}
                    description="Проверьте, что Ollama запущена и модель скачана."
                  />
                )}
              </>
            )}
          </div>
        </div>
      </Modal>
    );
  };

  const handleOptionsMenuKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    const items = Array.from(
      event.currentTarget.querySelectorAll<HTMLButtonElement>('[role^="menuitem"]:not(:disabled)'),
    );
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      setIsOptionsMenuOpen(false);
      optionsContainerRef.current
        ?.querySelector<HTMLButtonElement>('[aria-haspopup="menu"]')
        ?.focus({ preventScroll: true });
      return;
    }

    if (items.length === 0) {
      return;
    }

    const currentIndex = items.indexOf(document.activeElement as HTMLButtonElement);
    let nextIndex: number | null = null;
    if (event.key === 'ArrowDown') {
      nextIndex = currentIndex < 0 ? 0 : (currentIndex + 1) % items.length;
    } else if (event.key === 'ArrowUp') {
      nextIndex = currentIndex < 0 ? items.length - 1 : (currentIndex - 1 + items.length) % items.length;
    } else if (event.key === 'Home') {
      nextIndex = 0;
    } else if (event.key === 'End') {
      nextIndex = items.length - 1;
    }

    if (nextIndex !== null) {
      event.preventDefault();
      event.stopPropagation();
      items[nextIndex]?.focus({ preventScroll: true });
    }
  };

  const renderSkillPanel = () => (
    <section className={styles.skillPanel} aria-label="Скилы агента">
      <div className={styles.skillPanelHeader}>
        <span className={styles.skillPanelTitle}>
          <Sparkles size={15} />
          Скилы
        </span>
        <Button
          type="button"
          appearance="transparent"
          className={styles.skillPickerToggle}
          onClick={() => setIsSkillPickerOpen((current) => !current)}
        >
          {isSkillPickerOpen ? 'Свернуть' : 'Добавить скилы'}
        </Button>
      </div>

      {selectedSkills.length > 0 ? (
        <div className={styles.skillChips}>
          {selectedSkills.map((skill) => (
            <span key={skill.id} className={styles.skillChip}>
              <Button
                type="button"
                appearance="transparent"
                className={styles.skillChipLink}
                onClick={() => openSkillDetail(skill.id)}
                title={`Открыть скил ${skill.name}`}
              >
                {skill.name}
              </Button>
              <Button
                type="button"
                appearance="subtle"
                className={styles.skillChipRemove}
                onClick={() => removeSkill(skill.id)}
                aria-label={`Убрать скил ${skill.name}`}
                icon={<X size={12} />}
                iconOnly
              />
            </span>
          ))}
        </div>
      ) : (
        <p className={styles.skillHint}>Скилы не подключены. Они добавляют многоразовые инструкции SKILL.md в тестовые запуски и чат.</p>
      )}

      {isSkillPickerOpen && (
        <div className={styles.skillPicker}>
          {availableSkills.length > 0 ? availableSkills.map((skill) => {
            const selected = selectedSkillSet.has(skill.id);
            const unavailable = !isSkillAvailable(skill);
            return (
              <Checkbox
                key={skill.id}
                className={`${styles.skillOption} ${unavailable ? styles.skillOptionDisabled : ''}`}
                checked={selected}
                disabled={unavailable && !selected}
                onChange={() => toggleSkill(skill.id)}
              >
                  <span>
                  <strong>{skill.name}</strong>
                  <small>
                    {unavailable
                      ? `${skillStatusLabel(skill.status)} / ${skillValidationStatusLabel(skill.validationStatus)}`
                      : skill.description || skillValidationStatusLabel(skill.validationStatus)}
                  </small>
                  </span>
              </Checkbox>
            );
          }) : (
            <div className={styles.skillEmptyState}>
              <span>Сначала создайте или импортируйте скил в разделе «Скилы».</span>
              <Button type="button" appearance="secondary" size="small" onClick={() => navigate('/skills')}>
                Открыть скилы
              </Button>
            </div>
          )}
        </div>
      )}
    </section>
  );

  const renderEditor = () => (
    <section className={editorShellClassName} aria-label="Конструктор агента">
      <div className={styles.agentMeta}>
        <div className={styles.agentFields}>
          <Input
            className={styles.nameInput}
            value={draft.name}
            onChange={(event) => updateDraft('name', event.target.value)}
            placeholder="Введите название агента"
            aria-label="Имя агента"
            maxLength={NAME_MAX_LENGTH}
            data-testid="agent-builder-name"
          />
          <Textarea
            className={styles.descriptionInput}
            value={draft.description}
            onChange={(event) => updateDraft('description', event.target.value)}
            placeholder="Опишите, что делает агент"
            aria-label="Описание агента"
            maxLength={DESCRIPTION_MAX_LENGTH}
            data-testid="agent-builder-description"
          />
        </div>
        <div ref={optionsContainerRef} className={styles.displayOptions}>
          <Button
            type="button"
            appearance="subtle"
            className={styles.displayOptionsButton}
            aria-label="Дополнительные параметры"
            aria-haspopup="menu"
            aria-expanded={isOptionsMenuOpen}
            onClick={() => setIsOptionsMenuOpen((current) => !current)}
            data-testid="agent-builder-display-options"
            icon={<MoreHorizontal size={16} aria-hidden="true" />}
            iconOnly
          />

          {isOptionsMenuOpen && (
            <div
              ref={optionsMenuRef}
              className={styles.displayOptionsMenu}
              role="menu"
              aria-label="Дополнительные параметры конструктора"
              onKeyDown={handleOptionsMenuKeyDown}
            >
              {displayOptions.map((option) => {
                const isChecked = displaySettings[option.key];
                return (
                  <Button
                    key={option.key}
                    type="button"
                    appearance="subtle"
                    className={styles.displayOptionsItem}
                    role="menuitemcheckbox"
                    aria-checked={isChecked}
                    onClick={() => toggleDisplaySetting(option.key)}
                  >
                    <span className={styles.displayOptionsCheck} data-checked={isChecked ? 'true' : 'false'} aria-hidden="true">
                      {isChecked && <Check size={12} strokeWidth={3} />}
                    </span>
                    <span className={styles.displayOptionsLabel}>{option.label}</span>
                  </Button>
                );
              })}
              {editingAgentId && (
                <>
                  <div className={styles.displayOptionsSeparator} role="separator" />
                  <Button
                    type="button"
                    appearance="subtle"
                    className={`${styles.displayOptionsItem} ${styles.displayOptionsDanger}`}
                    role="menuitem"
                    onClick={handleDelete}
                  >
                    <span className={styles.displayOptionsIcon} aria-hidden="true">
                      <Trash2 size={14} />
                    </span>
                    <span className={styles.displayOptionsLabel}>Удалить агента</span>
                  </Button>
                </>
              )}
            </div>
          )}
        </div>
      </div>

      <div className={styles.promptToolbar}>
        <Button
          type="button"
          appearance="secondary"
          className={styles.modelSelectButton}
          onClick={openModelDialog}
          aria-haspopup="dialog"
          aria-expanded={isModelDialogOpen}
          data-testid="agent-builder-model-button"
        >
          <span data-testid="agent-builder-selected-model">{selectedModelLabel}</span>
          <ChevronsUpDown size={14} aria-hidden="true" />
        </Button>
        {!isPromptTemplateApplied && (
          <Button
            type="button"
            appearance="secondary"
            icon={<Plus size={16} />}
            onClick={handleApplyPromptTemplate}
          >
            Шаблон промпта
          </Button>
        )}
        <Button
          type="button"
          appearance={isTestMode ? 'primary' : 'secondary'}
          icon={<MessageSquareText size={16} />}
          onClick={handleOpenTestMode}
          data-testid="agent-builder-test-toggle"
        >
          Тест агента
        </Button>
      </div>

      {renderSkillPanel()}

      <div
        ref={promptEditorRef}
        className={promptEditorClassName}
        contentEditable
        role="textbox"
        aria-multiline="true"
        aria-label="Редактор промпта агента"
        spellCheck={false}
        data-empty={draft.prompt.length === 0 ? 'true' : 'false'}
        data-markdown={displaySettings.markdownFormat ? 'true' : 'false'}
        data-placeholder={PROMPT_PLACEHOLDER}
        data-testid="agent-builder-prompt"
        onInput={handlePromptInput}
        onPaste={handlePromptPaste}
        suppressContentEditableWarning
      />
    </section>
  );

  return (
    <div className={styles.builderRoot}>
      <PageHeader
        title={draft.name || 'Без названия'}
        actions={(
          <>
            <Button type="button" appearance="secondary" onClick={handleCloseBuilder} data-testid="agent-builder-close">
              Закрыть
            </Button>
            <Button
              type="button"
              appearance="primary"
              onClick={handleSave}
              disabled={!isDraftDirty || isSaving}
              loading={isSaving}
              data-testid="agent-builder-save"
            >
              Сохранить
            </Button>
          </>
        )}
      />

      <div className={workspaceClassName}>
        {renderEditor()}
        {isTestMode && renderTestPanel()}
      </div>
      {renderModelDialog()}
      {confirmation === 'close' ? (
        <Modal
          isOpen
          title="Закрыть конструктор?"
          onClose={() => setConfirmation(null)}
          footer={(
            <>
              <Button type="button" appearance="secondary" onClick={() => setConfirmation(null)}>Продолжить редактирование</Button>
              <Button type="button" appearance="primary" onClick={closeBuilderWithoutSaving}>Закрыть без сохранения</Button>
            </>
          )}
        >
          <p role="alert">Несохранённые изменения агента будут потеряны.</p>
        </Modal>
      ) : null}
      {confirmation === 'delete' ? (
        <Modal
          isOpen
          title={`Удалить агента «${draft.name || 'Без названия'}»?`}
          onClose={() => setConfirmation(null)}
          beforeClose={() => !isDeleting}
          footer={(
            <>
              <Button type="button" appearance="secondary" onClick={() => setConfirmation(null)} disabled={isDeleting}>Отмена</Button>
              <Button type="button" variant="danger" onClick={confirmDelete} loading={isDeleting}>Удалить агента</Button>
            </>
          )}
        >
          <p role="alert">Агент будет удалён из локального каталога. Это действие нельзя отменить.</p>
        </Modal>
      ) : null}
    </div>
  );
};
