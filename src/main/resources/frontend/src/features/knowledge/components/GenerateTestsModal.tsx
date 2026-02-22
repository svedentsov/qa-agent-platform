import React, { useState, useEffect } from 'react';
import { X, Play, Loader2, FileText, File, Settings } from 'lucide-react';
import toast from 'react-hot-toast';
import { UnifiedItem } from '../types';
import { TestCaseProject } from '../../testcases/types';
import * as testCaseApi from '../../testcases/api/testCaseApi';
import { generateTestsFromFile } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import styles from './GenerateTestsModal.module.css';

interface GenerateTestsModalProps {
  isOpen: boolean;
  onClose: () => void;
  items: UnifiedItem[];
}

type TestType = 'POSITIVE' | 'NEGATIVE' | 'BOUNDARY';

export const GenerateTestsModal: React.FC<GenerateTestsModalProps> = ({
  isOpen,
  onClose,
  items,
}) => {
  const { navigate } = useRouter();
  const [projects, setProjects] = useState<TestCaseProject[]>([]);
  const [selectedProjectId, setSelectedProjectId] = useState<string>('');
  const [isLoading, setIsLoading] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  
  // Настройки генерации тестов из файлов
  const [testTypes, setTestTypes] = useState<TestType[]>(['POSITIVE', 'NEGATIVE', 'BOUNDARY']);
  const [testCount, setTestCount] = useState<number>(5);
  const [assignedTo, setAssignedTo] = useState<string>('');
  const [additionalContext, setAdditionalContext] = useState<string>('');
  const [showAdvanced, setShowAdvanced] = useState(false);

  // Загрузка списка проектов
  useEffect(() => {
    if (isOpen) {
      loadProjects();
    }
  }, [isOpen]);

  const loadProjects = async () => {
    try {
      setIsLoading(true);
      const activeProjects = await testCaseApi.getActiveProjects();
      setProjects(activeProjects);
      if (activeProjects.length > 0) {
        setSelectedProjectId(activeProjects[0].id);
      }
    } catch (error) {
      console.error('Failed to load projects:', error);
      toast.error('Не удалось загрузить список проектов');
    } finally {
      setIsLoading(false);
    }
  };

  const handleTestTypeToggle = (type: TestType) => {
    setTestTypes(prev => 
      prev.includes(type) 
        ? prev.filter(t => t !== type)
        : [...prev, type]
    );
  };

  const handleSubmit = async () => {
    const pageItems = items.filter(item => item.type === 'page');
    const fileItems = items.filter(item => item.type === 'file');

    if (pageItems.length === 0 && fileItems.length === 0) {
      toast.error('Выберите хотя бы один элемент для генерации тестов');
      return;
    }

    if (fileItems.length > 0 && !selectedProjectId) {
      toast.error('Выберите проект для генерации тестов из файлов');
      return;
    }

    try {
      setIsSubmitting(true);

      // Обрабатываем страницы базы знаний
      if (pageItems.length > 0) {
        for (const item of pageItems) {
          await testCaseApi.importFromKnowledge({
            projectId: selectedProjectId,
            knowledgePageId: item.id,
            title: item.title,
            content: item.content,
          });
        }
        toast.success(`Импортировано ${pageItems.length} страниц для генерации тестов`);
      }

      // Обрабатываем файлы
      if (fileItems.length > 0) {
        for (const item of fileItems) {
          try {
            const result = await generateTestsFromFile(item.id, {
              fileId: item.id,
              projectId: selectedProjectId || undefined,
              testTypes: testTypes.length > 0 ? testTypes : undefined,
              count: testCount,
              assignedTo: assignedTo || undefined,
              additionalContext: additionalContext || undefined,
            });
            
            toast.success(
              `Сгенерировано ${result.totalCount} тест-кейсов из файла "${result.fileName}" ` +
              `(+: ${result.positiveCount}, -: ${result.negativeCount}, ~: ${result.boundaryCount})`
            );
          } catch (error) {
            console.error(`Failed to generate tests from file ${item.title}:`, error);
            toast.error(`Ошибка генерации тестов из файла "${item.title}": ${error instanceof Error ? error.message : 'Unknown error'}`);
          }
        }
      }

      onClose();

      // Перенаправляем на страницу проекта
      if (selectedProjectId) {
        navigate(`/tms/projects/${selectedProjectId}`);
      }
    } catch (error) {
      console.error('Failed to process items:', error);
      toast.error('Ошибка: ' + (error instanceof Error ? error.message : 'Unknown error'));
    } finally {
      setIsSubmitting(false);
    }
  };

  // Handle escape key
  React.useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown, true);
    return () => document.removeEventListener('keydown', handleKeyDown, true);
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  const pageItems = items.filter(item => item.type === 'page');
  const fileItems = items.filter(item => item.type === 'file');
  const hasFiles = fileItems.length > 0;

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
        <div className={styles.header}>
          <div className={styles.headerLeft}>
            <div className={styles.iconBox}>
              <Play size={20} strokeWidth={1.5} />
            </div>
            <div className={styles.titleRow}>
              <h3 className={styles.title}>Генерация тестов</h3>
              <span className={styles.category}>Из базы знаний</span>
            </div>
          </div>
          <button className={styles.closeButton} onClick={onClose}>
            <X size={20} />
          </button>
        </div>

        <div className={styles.body}>
          {/* Selected items info */}
          <div className={styles.selectedInfo}>
            <h4 className={styles.sectionTitle}>Выбрано элементов</h4>
            <div className={styles.statsRow}>
              {pageItems.length > 0 && (
                <span className={styles.statItem}>
                  <FileText size={14} />
                  {pageItems.length} страниц
                </span>
              )}
              {fileItems.length > 0 && (
                <span className={styles.statItem}>
                  <File size={14} />
                  {fileItems.length} файлов
                </span>
              )}
            </div>

            {(pageItems.length > 0 || fileItems.length > 0) && (
              <div className={styles.itemsList}>
                {pageItems.map(item => (
                  <div key={item.id} className={styles.itemRow}>
                    <FileText size={14} />
                    <span className={styles.itemTitle}>{item.title}</span>
                    <span className={styles.itemType}>страница</span>
                  </div>
                ))}
                {fileItems.map(item => (
                  <div key={item.id} className={styles.itemRow}>
                    <File size={14} />
                    <span className={styles.itemTitle}>{item.fileName || item.title}</span>
                    <span className={styles.itemType}>файл</span>
                  </div>
                ))}
              </div>
            )}
          </div>

          {/* Project selection */}
          <div className={styles.fieldGroup}>
            <label className={styles.label}>
              Проект для тест-кейсов {hasFiles && <span className={styles.required}>*</span>}
            </label>
            {isLoading ? (
              <div className={styles.loadingState}>
                <Loader2 className="animate-spin" size={16} />
                <span>Загрузка проектов...</span>
              </div>
            ) : projects.length === 0 ? (
              <div className={styles.emptyState}>
                <p>Нет активных проектов</p>
                <button
                  className={styles.linkButton}
                  onClick={() => {
                    onClose();
                    navigate('/tms');
                  }}
                >
                  Создать проект
                </button>
              </div>
            ) : (
              <select
                className={styles.select}
                value={selectedProjectId}
                onChange={(e) => setSelectedProjectId(e.target.value)}
                disabled={isSubmitting}
              >
                <option value="">Выберите проект...</option>
                {projects.map(project => (
                  <option key={project.id} value={project.id}>
                    {project.name}
                  </option>
                ))}
              </select>
            )}
          </div>

          {/* File generation settings - show only if files are selected */}
          {hasFiles && (
            <div className={styles.advancedSection}>
              <button 
                className={styles.advancedToggle}
                onClick={() => setShowAdvanced(!showAdvanced)}
                type="button"
              >
                <Settings size={16} />
                Настройки генерации из файлов
                <span className={styles.toggleIcon}>{showAdvanced ? '▲' : '▼'}</span>
              </button>
              
              {showAdvanced && (
                <div className={styles.advancedContent}>
                  {/* Test types */}
                  <div className={styles.fieldGroup}>
                    <label className={styles.label}>Типы тестов</label>
                    <div className={styles.checkboxGroup}>
                      <label className={styles.checkboxLabel}>
                        <input
                          type="checkbox"
                          checked={testTypes.includes('POSITIVE')}
                          onChange={() => handleTestTypeToggle('POSITIVE')}
                          disabled={isSubmitting}
                        />
                        <span>Позитивные</span>
                      </label>
                      <label className={styles.checkboxLabel}>
                        <input
                          type="checkbox"
                          checked={testTypes.includes('NEGATIVE')}
                          onChange={() => handleTestTypeToggle('NEGATIVE')}
                          disabled={isSubmitting}
                        />
                        <span>Негативные</span>
                      </label>
                      <label className={styles.checkboxLabel}>
                        <input
                          type="checkbox"
                          checked={testTypes.includes('BOUNDARY')}
                          onChange={() => handleTestTypeToggle('BOUNDARY')}
                          disabled={isSubmitting}
                        />
                        <span>Граничные</span>
                      </label>
                    </div>
                  </div>

                  {/* Test count */}
                  <div className={styles.fieldGroup}>
                    <label className={styles.label}>Количество тестов (на файл)</label>
                    <input
                      type="number"
                      className={styles.input}
                      value={testCount}
                      onChange={(e) => setTestCount(Math.max(1, parseInt(e.target.value) || 1))}
                      min={1}
                      max={20}
                      disabled={isSubmitting}
                    />
                  </div>

                  {/* Assigned to */}
                  <div className={styles.fieldGroup}>
                    <label className={styles.label}>Исполнитель</label>
                    <input
                      type="text"
                      className={styles.input}
                      value={assignedTo}
                      onChange={(e) => setAssignedTo(e.target.value)}
                      placeholder="Email или имя исполнителя"
                      disabled={isSubmitting}
                    />
                  </div>

                  {/* Additional context */}
                  <div className={styles.fieldGroup}>
                    <label className={styles.label}>Дополнительный контекст</label>
                    <textarea
                      className={styles.textarea}
                      value={additionalContext}
                      onChange={(e) => setAdditionalContext(e.target.value)}
                      placeholder="Дополнительная информация для генерации тестов..."
                      rows={3}
                      disabled={isSubmitting}
                    />
                  </div>
                </div>
              )}
            </div>
          )}

          {/* Info block */}
          <div className={styles.infoBlock}>
            <h4 className={styles.infoTitle}>Что будет сделано:</h4>
            <ul className={styles.infoList}>
              {pageItems.length > 0 && (
                <>
                  <li>Страницы базы знаний импортированы как источники</li>
                  <li>Запущена AI-генерация черновиков чек-листов</li>
                </>
              )}
              {hasFiles && (
                <>
                  <li>Файлы обработаны AI-агентом для извлечения требований</li>
                  <li>Сгенерированы тест-кейсы указанных типов</li>
                  <li>Тест-кейсы сохранены как черновики для ревью</li>
                </>
              )}
            </ul>
          </div>
        </div>

        <div className={styles.footer}>
          <button
            className={styles.secondaryBtn}
            onClick={onClose}
            disabled={isSubmitting}
          >
            Отмена
          </button>
          <button
            className={styles.primaryBtn}
            onClick={handleSubmit}
            disabled={isSubmitting || (pageItems.length === 0 && fileItems.length === 0) || (hasFiles && !selectedProjectId)}
          >
            {isSubmitting ? (
              <>
                <Loader2 className="animate-spin" size={16} />
                Обработка...
              </>
            ) : (
              <>
                <Play size={16} />
                Сгенерировать тесты
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};
