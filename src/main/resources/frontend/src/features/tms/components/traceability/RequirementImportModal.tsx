import React, { useEffect, useMemo, useState } from 'react';
import { BookOpen, FileText, Loader2, Settings2, Sparkles } from 'lucide-react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as knowledgeApi from '../../../knowledge/api/knowledgeApi';
import { api as fileApi } from '../../../../api';
import {
  extractAndMatch,
  extractRequirements,
  ExtractRequest,
  RequirementPriority,
  RequirementType,
} from '../../api/requirementsApi';
import { ModalOverlay, Button } from '../../../../components';
import { FileDto, KnowledgePage, Page } from '../../../../types';
import styles from '../ImportSourceModal.module.css';

interface RequirementImportModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId: string;
  onImportComplete?: () => void;
  onExtractStart?: () => void;
}

type ExtractionMode = 'STRICT' | 'BALANCED' | 'MAX_COVERAGE';
type ImportPriority = 'AUTO' | RequirementPriority;
type SelectableKnowledgePage = KnowledgePage & { id: string };

const TYPE_OPTIONS: { value: RequirementType; label: string }[] = [
  { value: 'FUNCTIONAL', label: 'Функциональные' },
  { value: 'NON_FUNCTIONAL', label: 'Нефункциональные' },
  { value: 'BUSINESS_RULE', label: 'Бизнес-правила' },
  { value: 'CONSTRAINT', label: 'Ограничения' },
  { value: 'SECURITY', label: 'Безопасность' },
  { value: 'PERFORMANCE', label: 'Производительность' },
  { value: 'USABILITY', label: 'Юзабилити' },
];

const PRIORITY_OPTIONS: { value: ImportPriority; label: string }[] = [
  { value: 'AUTO', label: 'Авто' },
  { value: 'CRITICAL', label: 'Критический' },
  { value: 'HIGH', label: 'Высокий' },
  { value: 'MEDIUM', label: 'Средний' },
  { value: 'LOW', label: 'Низкий' },
  { value: 'OPTIONAL', label: 'Опциональный' },
];

const MODE_THRESHOLDS: Record<ExtractionMode, number> = {
  STRICT: 0.8,
  BALANCED: 0.65,
  MAX_COVERAGE: 0.45,
};

const ensureSuccessfulExtraction = (result: {
  status?: string;
  summary?: string;
  error?: string;
  details?: Record<string, unknown>;
}) => {
  if (!result?.status || result.status === 'SUCCESS') {
    return;
  }

  const detailsError = typeof result.details?.error === 'string' ? result.details.error : undefined;
  throw new Error(result.summary || result.error || detailsError || 'Извлечение требований завершилось с ошибкой');
};

const hasKnowledgePageId = (page: KnowledgePage): page is SelectableKnowledgePage => {
  return typeof page.id === 'string' && page.id.trim().length > 0;
};

export const RequirementImportModal: React.FC<RequirementImportModalProps> = ({
  isOpen,
  onClose,
  projectId,
  onImportComplete,
  onExtractStart,
}) => {
  const queryClient = useQueryClient();
  const [selectedPageIds, setSelectedPageIds] = useState<string[]>([]);
  const [selectedFileIds, setSelectedFileIds] = useState<string[]>([]);
  const [isExtracting, setIsExtracting] = useState(false);
  const [autoMatch, setAutoMatch] = useState(true);
  const [extractionMode, setExtractionMode] = useState<ExtractionMode>('BALANCED');
  const [confidenceThreshold, setConfidenceThreshold] = useState(MODE_THRESHOLDS.BALANCED);
  const [selectedTypes, setSelectedTypes] = useState<RequirementType[]>(TYPE_OPTIONS.map((o) => o.value));
  const [priority, setPriority] = useState<ImportPriority>('AUTO');
  const [maxRequirements, setMaxRequirements] = useState(12);

  useEffect(() => {
    if (!isOpen) {
      return;
    }
    setSelectedPageIds([]);
    setSelectedFileIds([]);
    setIsExtracting(false);
    setAutoMatch(true);
    setExtractionMode('BALANCED');
    setConfidenceThreshold(MODE_THRESHOLDS.BALANCED);
    setSelectedTypes(TYPE_OPTIONS.map((o) => o.value));
    setPriority('AUTO');
    setMaxRequirements(12);
  }, [isOpen]);

  const toggleType = (type: RequirementType) => {
    setSelectedTypes((prev) => (prev.includes(type) ? prev.filter((t) => t !== type) : [...prev, type]));
  };

  const handleModeChange = (mode: ExtractionMode) => {
    setExtractionMode(mode);
    setConfidenceThreshold(MODE_THRESHOLDS[mode]);
  };

  const knowledgeQuery = useQuery<KnowledgePage[]>({
    queryKey: ['knowledge-pages-for-requirements'],
    queryFn: () => knowledgeApi.getKnowledgePages(),
    enabled: isOpen,
  });

  const filesQuery = useQuery<FileDto[]>({
    queryKey: ['files-for-requirements'],
    queryFn: async () => {
      const page: Page<FileDto> = await fileApi.getFiles({ page: 0, size: 100, sort: 'createdAt', direction: 'DESC', query: '' });
      return page.content;
    },
    enabled: isOpen,
  });

  const availablePages = useMemo(() => (knowledgeQuery.data || []).filter(hasKnowledgePageId), [knowledgeQuery.data]);
  const availableFiles = useMemo(() => filesQuery.data || [], [filesQuery.data]);

  const extractMutation = useMutation({
    mutationFn: async (request: ExtractRequest) => (autoMatch ? extractAndMatch(request) : extractRequirements(request)),
  });

  const handleExtract = () => {
    if (selectedPageIds.length === 0 && selectedFileIds.length === 0) {
      toast.error('Выберите страницы или файлы для извлечения требований');
      return;
    }
    if (selectedTypes.length === 0) {
      toast.error('Выберите хотя бы один тип требований');
      return;
    }

    const selectedPageIdSet = new Set(selectedPageIds);
    const selectedFileIdSet = new Set(selectedFileIds);
    const pagesToProcess = availablePages.filter((page) => selectedPageIdSet.has(page.id));
    const filesToProcess = availableFiles.filter((file) => selectedFileIdSet.has(file.id));

    onExtractStart?.();
    onClose();

    const processExtraction = async () => {
      setIsExtracting(true);
      let successCount = 0;
      let failureCount = 0;

      for (const page of pagesToProcess) {
        if (!page) continue;
        const request: ExtractRequest = {
          projectId,
          documentTitle: page.title,
          documentContent: page.content || '',
          sourceType: 'KNOWLEDGE_BASE',
          sourceId: page.id,
          sourceReference: page.title,
          confidenceThreshold,
          extractionMode,
          types: selectedTypes,
          priority: priority === 'AUTO' ? undefined : priority,
          maxRequirements,
        };
        try {
          const result = await extractMutation.mutateAsync(request);
          ensureSuccessfulExtraction(result);
          successCount += 1;
        } catch (error) {
          failureCount += 1;
          console.error('Не удалось извлечь требования из страницы:', page.id, error);
        }
      }

      for (const file of filesToProcess) {
        if (!file) continue;
        const request: ExtractRequest = {
          projectId,
          documentTitle: file.fileName || 'Без названия',
          documentContent: '',
          sourceType: 'FILE',
          sourceId: file.id,
          sourceReference: file.fileName,
          confidenceThreshold,
          extractionMode,
          types: selectedTypes,
          priority: priority === 'AUTO' ? undefined : priority,
          maxRequirements,
        };
        try {
          const result = await extractMutation.mutateAsync(request);
          ensureSuccessfulExtraction(result);
          successCount += 1;
        } catch (error) {
          failureCount += 1;
          console.error('Не удалось извлечь требования из файла:', file.id, error);
        }
      }

      queryClient.invalidateQueries({ queryKey: ['projectRequirements', projectId] });
      queryClient.invalidateQueries({ queryKey: ['requirements', projectId] });
      queryClient.invalidateQueries({ queryKey: ['traceabilityMatrix', projectId] });
      queryClient.invalidateQueries({ queryKey: ['coverageStats', projectId] });
      queryClient.invalidateQueries({ queryKey: ['requirementLinks', projectId] });

      if (failureCount === 0) {
        const modeText = autoMatch ? 'Импорт и сопоставление завершены' : 'Извлечение требований завершено';
        toast.success(`${modeText}: ${successCount} источников`);
      } else {
        toast(`Готово: успешно ${successCount}, с ошибками ${failureCount}`, { icon: '⚠️' });
      }

      setIsExtracting(false);
      onImportComplete?.();
    };

    processExtraction().catch((error) => {
      console.error('Извлечение требований завершилось с ошибкой:', error);
      setIsExtracting(false);
      onImportComplete?.();
      toast.error('Не удалось завершить извлечение требований');
    });
  };

  const handleClose = () => {
    if (isExtracting || extractMutation.isPending) return;
    onClose();
  };

  const isLoading = isExtracting || extractMutation.isPending;
  const totalSelected = selectedPageIds.length + selectedFileIds.length;

  return (
    <ModalOverlay isOpen={isOpen} onClose={handleClose} title="Импорт требований" hideClose>
      <div style={{ marginBottom: '16px' }}>
        <p style={{ color: '#6b7280', fontSize: '14px' }}>
          Выберите источники и параметры извлечения. ИИ-агент проанализирует документы и создаст требования.
        </p>
      </div>

      <div className={styles.field}>
        <label className={styles.label}>
          <Settings2 size={16} style={{ marginRight: '6px' }} />
          Параметры извлечения
        </label>

        <div className={styles.settingsGrid}>
          <div>
            <div className={styles.settingTitle}>Типы требований</div>
            <div className={styles.typeOptionsInline}>
              {TYPE_OPTIONS.map((option) => (
                <label key={option.value} className={styles.typeCheckItem}>
                  <input
                    type="checkbox"
                    checked={selectedTypes.includes(option.value)}
                    onChange={() => toggleType(option.value)}
                    disabled={isLoading}
                  />
                  <span>{option.label}</span>
                </label>
              ))}
            </div>
          </div>

          <div>
            <div className={styles.settingTitle}>Приоритет</div>
            <div className={styles.modeOptions}>
              {PRIORITY_OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  className={`${styles.modeOption} ${priority === option.value ? styles.modeOptionActive : ''}`}
                  onClick={() => setPriority(option.value)}
                  disabled={isLoading}
                >
                  <span className={styles.modeLabel}>{option.label}</span>
                </button>
              ))}
            </div>
          </div>

          <div>
            <div className={styles.settingTitle}>
              Максимум требований: <strong>{maxRequirements}</strong>
            </div>
            <input
              type="range"
              min="3"
              max="40"
              value={maxRequirements}
              onChange={(e) => setMaxRequirements(Number(e.target.value))}
              className={styles.countSlider}
              disabled={isLoading}
            />
            <div className={styles.countLabels}>
              <span>3</span>
              <span>40</span>
            </div>
          </div>

          <div>
            <div className={styles.settingTitle}>Режим извлечения</div>
            <div className={styles.modeOptions}>
              <button
                type="button"
                className={`${styles.modeOption} ${extractionMode === 'STRICT' ? styles.modeOptionActive : ''}`}
                onClick={() => handleModeChange('STRICT')}
                disabled={isLoading}
              >
                <span className={styles.modeLabel}>Строгий</span>
                <span className={styles.modeDesc}>Минимум шума</span>
              </button>
              <button
                type="button"
                className={`${styles.modeOption} ${extractionMode === 'BALANCED' ? styles.modeOptionActive : ''}`}
                onClick={() => handleModeChange('BALANCED')}
                disabled={isLoading}
              >
                <span className={styles.modeLabel}>Баланс</span>
                <span className={styles.modeDesc}>По умолчанию</span>
              </button>
              <button
                type="button"
                className={`${styles.modeOption} ${extractionMode === 'MAX_COVERAGE' ? styles.modeOptionActive : ''}`}
                onClick={() => handleModeChange('MAX_COVERAGE')}
                disabled={isLoading}
              >
                <span className={styles.modeLabel}>Полный</span>
                <span className={styles.modeDesc}>Макс. покрытие</span>
              </button>
            </div>
          </div>

          <div>
            <div className={styles.settingTitle}>
              Порог уверенности: <strong>{Math.round(confidenceThreshold * 100)}%</strong>
            </div>
            <input
              type="range"
              min="30"
              max="95"
              value={Math.round(confidenceThreshold * 100)}
              onChange={(e) => setConfidenceThreshold(Number(e.target.value) / 100)}
              className={styles.countSlider}
              disabled={isLoading}
            />
            <div className={styles.countLabels}>
              <span>30%</span>
              <span>95%</span>
            </div>
          </div>

          <label className={styles.switchRow}>
            <input type="checkbox" checked={autoMatch} onChange={(e) => setAutoMatch(e.target.checked)} disabled={isLoading} />
            <div className={styles.switchContent}>
              <span className={styles.switchTitle}>Автоматически сопоставлять с тест-кейсами</span>
              <span className={styles.switchHint}>
                {autoMatch ? 'Извлечение + построение связей' : 'Только извлечение требований'}
              </span>
            </div>
          </label>
        </div>
      </div>

      <div className={styles.field}>
        <label className={styles.label}>
          <BookOpen size={16} style={{ marginRight: '6px' }} />
          Страницы базы знаний
        </label>
        {knowledgeQuery.isLoading ? (
          <div className={styles.loadingField}>
            <Loader2 className="spin" size={16} />
            <span>Загрузка страниц...</span>
          </div>
        ) : knowledgeQuery.isError ? (
          <div className={styles.emptyField}>
            <span>Ошибка загрузки страниц</span>
            <Button variant="secondary" size="small" onClick={() => knowledgeQuery.refetch()} style={{ marginTop: '8px' }}>
              Повторить
            </Button>
          </div>
        ) : availablePages.length === 0 ? (
          <div className={styles.emptyField}>
            <span>Нет доступных страниц</span>
          </div>
        ) : (
          <div className={styles.fileList} role="list">
            {availablePages.map((page) => {
              const isChecked = selectedPageIds.includes(page.id);
              return (
                <label key={page.id} className={styles.fileItem}>
                  <input
                    type="checkbox"
                    className={styles.fileCheckbox}
                    checked={isChecked}
                    onChange={(e) => {
                      const next = new Set(selectedPageIds);
                      if (e.target.checked) next.add(page.id);
                      else next.delete(page.id);
                      setSelectedPageIds(Array.from(next));
                    }}
                  />
                  <span className={styles.fileName}>{page.title}</span>
                  {page.status && <span className={styles.fileMeta}>{page.status}</span>}
                </label>
              );
            })}
          </div>
        )}
      </div>

      <div className={styles.field}>
        <label className={styles.label}>
          <FileText size={16} style={{ marginRight: '6px' }} />
          Файлы
        </label>
        {filesQuery.isLoading ? (
          <div className={styles.loadingField}>
            <Loader2 className="spin" size={16} />
            <span>Загрузка файлов...</span>
          </div>
        ) : filesQuery.isError ? (
          <div className={styles.emptyField}>
            <span>Ошибка загрузки файлов</span>
            <Button variant="secondary" size="small" onClick={() => filesQuery.refetch()} style={{ marginTop: '8px' }}>
              Повторить
            </Button>
          </div>
        ) : availableFiles.length === 0 ? (
          <div className={styles.emptyField}>
            <span>Нет доступных файлов</span>
          </div>
        ) : (
          <div className={styles.fileList} role="list">
            {availableFiles.map((file) => {
              const isChecked = selectedFileIds.includes(file.id);
              return (
                <label key={file.id} className={styles.fileItem}>
                  <input
                    type="checkbox"
                    className={styles.fileCheckbox}
                    checked={isChecked}
                    onChange={(e) => {
                      const next = new Set(selectedFileIds);
                      if (e.target.checked) next.add(file.id);
                      else next.delete(file.id);
                      setSelectedFileIds(Array.from(next));
                    }}
                  />
                  <span className={styles.fileName}>{file.fileName || 'Без названия'}</span>
                  {file.fileSize && <span className={styles.fileMeta}>{(file.fileSize / 1024).toFixed(1)} KB</span>}
                </label>
              );
            })}
          </div>
        )}
      </div>

      {totalSelected > 0 && <div className={styles.hint}>Выбрано источников: {totalSelected}</div>}

      <div className={styles.footer}>
        <Button variant="secondary" onClick={handleClose} disabled={isLoading}>
          Отменить
        </Button>
        <Button
          variant="primary"
          onClick={handleExtract}
          disabled={isLoading || totalSelected === 0 || selectedTypes.length === 0}
          icon={isLoading ? <Loader2 size={16} className="spin" /> : <Sparkles size={16} />}
        >
          {isLoading ? 'Извлечение...' : autoMatch ? 'Импортировать и связать' : 'Извлечь требования'}
        </Button>
      </div>
    </ModalOverlay>
  );
};

export default RequirementImportModal;
