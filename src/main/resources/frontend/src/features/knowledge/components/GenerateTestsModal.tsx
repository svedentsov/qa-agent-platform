import React, { useState, useEffect } from 'react';
import { Play, Loader2, FileText, File, Settings, Link } from 'lucide-react';
import toast from 'react-hot-toast';
import { getUnifiedFileProjectId, UnifiedItem } from '../types';
import { TestCaseProject, TestCaseTypeType } from '../../tms/types';
import * as testCaseApi from '../../tms/api/testCaseApi';
import { generateTestsFromFile, api } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import { 
  ModalOverlay, 
  Button, 
  Select, 
  Input, 
  Textarea, 
  Checkbox,
  FormGroup,
  CollapsibleSection 
} from '../../../components';
import styles from './GenerateTestsModal.module.css';

interface GenerateTestsModalProps {
  isOpen: boolean;
  onClose: () => void;
  items: UnifiedItem[];
}

type TestType = TestCaseTypeType;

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
  
  // Общие настройки генерации тестов
  const [testTypes, setTestTypes] = useState<TestType[]>(['POSITIVE', 'NEGATIVE', 'EDGE_CASE']);
  const [testCount, setTestCount] = useState<number>(5);
  const [assignedTo, setAssignedTo] = useState<string>('');
  const [additionalContext, setAdditionalContext] = useState<string>('');
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [linkFilesToProject, setLinkFilesToProject] = useState(true);

  // Загрузка списка проектов
  useEffect(() => {
    if (isOpen) {
      loadProjects();
      setLinkFilesToProject(true);
      setShowAdvanced(false);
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
      console.error('Не удалось загрузить проекты:', error);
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

    if (!selectedProjectId) {
      toast.error('Выберите проект для генерации тестов');
      return;
    }

    try {
      setIsSubmitting(true);

      // Обрабатываем страницы базы знаний
      if (pageItems.length > 0) {
        for (const item of pageItems) {
          try {
            const source = await testCaseApi.importFromKnowledge({
              projectId: selectedProjectId,
              knowledgePageId: item.id,
              title: item.title,
              content: item.content,
            });
            
            await testCaseApi.generateDraft(source.id, {
              testTypes: testTypes.length > 0 ? testTypes : undefined,
              count: testCount,
              assignedTo: assignedTo || undefined,
              additionalContext: additionalContext || undefined,
            });
            
            toast.success(`Страница "${item.title}" импортирована и запущена генерация`);
          } catch (error) {
            console.error(`Не удалось обработать страницу ${item.title}:`, error);
            toast.error(`Ошибка обработки страницы "${item.title}": ${error instanceof Error ? error.message : 'Неизвестная ошибка'}`);
          }
        }
      }

      // Обрабатываем файлы
      if (fileItems.length > 0) {
        for (const item of fileItems) {
          try {
            if (linkFilesToProject) {
              const currentProjectId = getUnifiedFileProjectId(item);
              
              if (currentProjectId !== selectedProjectId) {
                await api.linkFileToProject(item.id, selectedProjectId);
              }
            }
            
            const result = await generateTestsFromFile(item.id, {
              fileId: item.id,
              projectId: selectedProjectId,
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
            console.error(`Не удалось сгенерировать тесты из файла ${item.title}:`, error);
            toast.error(`Ошибка генерации тестов из файла "${item.title}": ${error instanceof Error ? error.message : 'Неизвестная ошибка'}`);
          }
        }
      }

      onClose();

      if (selectedProjectId) {
        navigate(`/tms/projects/${selectedProjectId}`);
      }
    } catch (error) {
      console.error('Не удалось обработать элементы:', error);
      toast.error('Ошибка: ' + (error instanceof Error ? error.message : 'Неизвестная ошибка'));
    } finally {
      setIsSubmitting(false);
    }
  };

  const pageItems = items.filter(item => item.type === 'page');
  const fileItems = items.filter(item => item.type === 'file');
  const hasFiles = fileItems.length > 0;
  const hasItems = pageItems.length > 0 || fileItems.length > 0;

  const projectOptions = projects.map(project => ({
    value: project.id,
    label: project.name,
  }));

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title="Генерация тестов"
    >
      <div className={styles.body}>
        {/* Selected items info */}
        <div className={styles.selectedInfo}>
          <h4 className={styles.sectionTitle}>Выбрано элементов</h4>
          <div className={styles.statsRow}>
            {pageItems.length > 0 && (
              <span className={styles.statItem}>
                <FileText size={14} />
                {pageItems.length} {pageItems.length === 1 ? 'страница' : 'страниц'}
              </span>
            )}
            {fileItems.length > 0 && (
              <span className={styles.statItem}>
                <File size={14} />
                {fileItems.length} {fileItems.length === 1 ? 'файл' : 'файлов'}
              </span>
            )}
          </div>

          {hasItems && (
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
        <FormGroup label="Проект для тест-кейсов" required>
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
            <Select
              options={projectOptions}
              placeholder="Выберите проект..."
              value={selectedProjectId}
              onChange={(e) => setSelectedProjectId(e.target.value)}
              disabled={isSubmitting}
            />
          )}
        </FormGroup>

        {/* Link files to project option */}
        {hasFiles && selectedProjectId && (
          <FormGroup hint="Файлы будут отображаться в источниках проекта">
            <Checkbox
              checked={linkFilesToProject}
              onChange={(e) => setLinkFilesToProject(e.target.checked)}
              disabled={isSubmitting}
              icon={<Link size={14} />}
            >
              Привязать файлы к проекту
            </Checkbox>
          </FormGroup>
        )}

        {/* Generation settings */}
        {hasItems && (
          <CollapsibleSection
            title="Настройки генерации"
            icon={<Settings size={16} />}
            isOpen={showAdvanced}
            onToggle={() => setShowAdvanced(!showAdvanced)}
          >
            {/* Test types */}
            <FormGroup label="Типы тестов">
              <div className={styles.checkboxGroup}>
                <Checkbox
                  checked={testTypes.includes('POSITIVE')}
                  onChange={() => handleTestTypeToggle('POSITIVE')}
                  disabled={isSubmitting}
                >
                  Позитивные
                </Checkbox>
                <Checkbox
                  checked={testTypes.includes('NEGATIVE')}
                  onChange={() => handleTestTypeToggle('NEGATIVE')}
                  disabled={isSubmitting}
                >
                  Негативные
                </Checkbox>
                <Checkbox
                  checked={testTypes.includes('EDGE_CASE')}
                  onChange={() => handleTestTypeToggle('EDGE_CASE')}
                  disabled={isSubmitting}
                >
                  Граничные
                </Checkbox>
              </div>
            </FormGroup>

            {/* Test count */}
            <FormGroup label="Количество тестов (на элемент)">
              <Input
                type="number"
                value={testCount}
                onChange={(e) => setTestCount(Math.max(1, parseInt(e.target.value) || 1))}
                min={1}
                max={20}
                disabled={isSubmitting}
              />
            </FormGroup>

            {/* Assigned to */}
            <FormGroup label="Исполнитель">
              <Input
                value={assignedTo}
                onChange={(e) => setAssignedTo(e.target.value)}
                placeholder="Email или имя исполнителя"
                disabled={isSubmitting}
              />
            </FormGroup>

            {/* Additional context */}
            <FormGroup label="Дополнительный контекст">
              <Textarea
                value={additionalContext}
                onChange={(e) => setAdditionalContext(e.target.value)}
                placeholder="Дополнительная информация для генерации тестов..."
                rows={3}
                disabled={isSubmitting}
              />
            </FormGroup>
          </CollapsibleSection>
        )}

        {/* Info block */}
        <div className={styles.infoBlock}>
          <h4 className={styles.infoTitle}>Что будет сделано:</h4>
          <ul className={styles.infoList}>
            {pageItems.length > 0 && (
              <li>Страницы базы знаний импортированы как источники проекта</li>
            )}
            {hasFiles && (
              <li>Файлы обработаны ИИ-агентом для извлечения требований</li>
            )}
            <li>Сгенерированы тест-кейсы выбранных типов</li>
            <li>Тест-кейсы сохранены как черновики для ревью</li>
          </ul>
        </div>
      </div>

      <div className={styles.footer}>
        <Button
          variant="secondary"
          onClick={onClose}
          disabled={isSubmitting}
        >
          Отмена
        </Button>
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={isSubmitting || !hasItems || !selectedProjectId}
          loading={isSubmitting}
          icon={<Play size={16} />}
        >
          Сгенерировать тесты
        </Button>
      </div>
    </ModalOverlay>
  );
};
