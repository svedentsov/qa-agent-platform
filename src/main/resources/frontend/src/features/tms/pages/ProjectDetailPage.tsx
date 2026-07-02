import React, { useEffect, useState } from 'react';
import {
  Plus,
  RefreshCw,
  ExternalLink,
  Trash2,
  Edit3,
  Play,
  Sparkles,
  Clock
} from 'lucide-react';
import { TestCaseProject, TestCaseSource, ChecklistDraft, TestCase } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { PipelineRunnerModal } from '../components/PipelineRunnerModal';
import { ApprovalQueuePanel } from '../components/ApprovalQueuePanel';
import { useRouter } from '../../../hooks/useRouter';
import { useProjectId } from '../hooks/useTestCaseParams';
import { Button, PageHeader, SectionHeader } from '../components/shared';
import { Heading } from '../../../components/elements';
import sharedStyles from './styles/shared.module.css';
import styles from './ProjectDetailPage.module.css';
import toast from 'react-hot-toast';

export const ProjectDetailPage: React.FC = () => {
  const projectId = useProjectId();
  const { navigate } = useRouter();

  const [project, setProject] = useState<TestCaseProject | null>(null);
  const [sources, setSources] = useState<TestCaseSource[]>([]);
  const [drafts, setDrafts] = useState<ChecklistDraft[]>([]);
  const [testCases, setTestCases] = useState<TestCase[]>([]);
  const [loading, setLoading] = useState(false);
  const [showImportModal, setShowImportModal] = useState(false);
  const [showPipelineModal, setShowPipelineModal] = useState(false);
  const [showApprovalPanel, setShowApprovalPanel] = useState(false);

  useEffect(() => {
    if (projectId) {
      loadData();
    }
  }, [projectId]);

  const loadData = async () => {
    if (!projectId) return;

    try {
      setLoading(true);
      const [projectData, sourcesData, draftsData, testCasesData] = await Promise.all([
        api.getProject(projectId),
        api.getSourcesByProject(projectId),
        api.getDraftsByProject(projectId),
        api.getTestCasesByProject(projectId)
      ]);

      setProject(projectData);
      setSources(sourcesData);
      setDrafts(draftsData);
      setTestCases(testCasesData);
    } catch (error) {
      console.error('Не удалось загрузить данные проекта:', error);
    } finally {
      setLoading(false);
    }
  };

  const handleImportFromConfluence = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!projectId) return;

    const formData = new FormData(e.currentTarget);

    try {
      await api.importFromConfluence({
        projectId,
        confluenceUrl: formData.get('confluenceUrl') as string,
        confluencePageId: formData.get('confluencePageId') as string || undefined,
        title: formData.get('title') as string || undefined
      });
      setShowImportModal(false);
      loadData();
    } catch (error) {
      console.error('Не удалось выполнить импорт:', error);
    }
  };

  const handleGenerateDraft = async (sourceId: string) => {
    try {
      await api.generateDraft(sourceId, {});
      // Poll for updates
      setTimeout(loadData, 2000);
    } catch (error) {
      console.error('Не удалось сгенерировать черновик:', error);
    }
  };

  const handleArchiveProject = async () => {
    if (!projectId || !confirm('Вы уверены, что хотите архивировать этот проект?')) return;

    try {
      await api.archiveProject(projectId);
      navigate('/tms');
    } catch (error) {
      console.error('Не удалось архивировать проект:', error);
    }
  };

  if (loading) {
    return <div className={sharedStyles.loading}>Загрузка...</div>;
  }

  if (!project) {
    return <div className={sharedStyles.error}>Проект не найден</div>;
  }

  return (
    <>
      <PageHeader
        title={project.name}
        onBack={() => navigate('/tms')}
        badges={<StatusBadge status={project.status} />}
        actions={[
          {
            label: 'Запустить пайплайн',
            icon: <Sparkles size={16} />,
            onClick: () => setShowPipelineModal(true)
          },
          {
            label: 'Утверждения',
            icon: <Clock size={16} />,
            onClick: () => setShowApprovalPanel(!showApprovalPanel)
          },
          {
            label: 'Импорт из Confluence',
            icon: <Plus size={16} />,
            onClick: () => setShowImportModal(true)
          },
          {
            label: 'Архивировать',
            icon: <Trash2 size={16} />,
            variant: 'danger',
            onClick: handleArchiveProject
          }
        ]}
      />

      <div className={sharedStyles['page-container']}>
        {project.description && (
          <p className={styles['project-description']}>{project.description}</p>
        )}


      <section className={styles.section}>
        <Heading level={2} className={styles['section-title']}>Тест-кейсы</Heading>
        <div className={styles['testcases-list']}>
          {testCases.map(tc => (
            <div
              key={tc.id}
              className={styles['testcase-card']}
              onClick={() => navigate(`/tms/${tc.id}`)}
            >
              <div className={styles['testcase-header']}>
                <h4>{tc.title}</h4>
                <StatusBadge status={tc.status} />
              </div>
              <div className={styles['testcase-meta']}>
                <StatusBadge status={tc.type} type="type" />
                <StatusBadge status={tc.priority} type="priority" />
              </div>
              <p className={styles['testcase-preview']}>{tc.steps.slice(0, 2).join(' → ')}...</p>
            </div>
          ))}
          {testCases.length === 0 && (
            <div className={styles['empty-tab']}>
              <p>Нет тест-кейсов. Создайте из черновика или добавьте вручную.</p>
            </div>
          )}
        </div>
      </section>

      <section className={styles.section}>
        <Heading level={2} className={styles['section-title']}>Черновики</Heading>
        <div className={styles['drafts-list']}>
          {drafts.map(draft => (
            <div
              key={draft.id}
              className={styles['draft-card']}
              onClick={() => navigate(`/tms/drafts/${draft.id}`)}
            >
              <div className={styles['draft-header']}>
                <span className={styles['draft-id']}>Черновик #{draft.id.slice(0, 8)}</span>
                <StatusBadge status={draft.status} />
              </div>
              <div className={styles['draft-stats']}>
                <span>{draft.draftItems.length} пунктов</span>
                {draft.humanReviewed && <span>✓ Проверено</span>}
              </div>
              <div className={styles['draft-actions']}>
                {draft.status === 'DRAFT' && (
                  <Button
                    size="small"
                    icon={<Edit3 size={14} />}
                    onClick={(e) => {
                      e.stopPropagation();
                      navigate(`/tms/drafts/${draft.id}/edit`);
                    }}
                  >
                    Редактировать
                  </Button>
                )}
                {draft.status === 'APPROVED' && (
                  <Button
                    variant="primary"
                    size="small"
                    icon={<Play size={14} />}
                    onClick={(e) => {
                      e.stopPropagation();
                      handleGenerateDraft(draft.sourceId);
                    }}
                  >
                    Сгенерировать тест-кейсы
                  </Button>
                )}
              </div>
            </div>
          ))}
          {drafts.length === 0 && (
            <div className={styles['empty-tab']}>
              <p>Нет черновиков. Импортируйте из Confluence для генерации.</p>
            </div>
          )}
        </div>
      </section>

      <section className={styles.section}>
        <Heading level={2} className={styles['section-title']}>Отслеживание</Heading>
        <div className={styles['sources-list']}>
          {sources.map(source => (
            <div key={source.id} className={styles['source-card']}>
              <div className={styles['source-header']}>
                <h4>{source.title}</h4>
                <span className={styles['source-type']}>{source.sourceType}</span>
              </div>
              {source.confluenceUrl && (
                <a
                  href={source.confluenceUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className={styles['source-link']}
                >
                  <ExternalLink size={14} />
                  Открыть в Confluence
                </a>
              )}
              <Button
                size="small"
                icon={<RefreshCw size={14} />}
                onClick={() => handleGenerateDraft(source.id)}
              >
                Перегенерировать черновик
              </Button>
            </div>
          ))}
          {sources.length === 0 && (
            <div className={styles['empty-tab']}>
              <p>Нет источников. Импортируйте страницу из Confluence.</p>
            </div>
          )}
        </div>
      </section>

      {showImportModal && (
        <div className={sharedStyles['modal-overlay']} onClick={() => setShowImportModal(false)}>
          <div className={sharedStyles.modal} onClick={(e) => e.stopPropagation()}>
            <h2>Импорт из Confluence</h2>
            <form onSubmit={handleImportFromConfluence}>
              <div className={sharedStyles['form-group']}>
                <label htmlFor="title">Название</label>
                <input
                  type="text"
                  id="title"
                  name="title"
                  placeholder="Например: User Story - Авторизация"
                />
              </div>
              <div className={sharedStyles['form-group']}>
                <label htmlFor="confluenceUrl">URL страницы *</label>
                <input
                  type="url"
                  id="confluenceUrl"
                  name="confluenceUrl"
                  required
                  placeholder="https://wiki.company.com/pages/viewpage.action?pageId=12345"
                />
              </div>
              <div className={sharedStyles['form-group']}>
                <label htmlFor="confluencePageId">Page ID</label>
                <input
                  type="text"
                  id="confluencePageId"
                  name="confluencePageId"
                  placeholder="12345"
                />
              </div>
              <div className={sharedStyles['modal-actions']}>
                <Button variant="secondary" onClick={() => setShowImportModal(false)}>
                  Отмена
                </Button>
                <Button variant="primary" type="submit">
                  Импортировать
                </Button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Pipeline Runner Modal */}
      <PipelineRunnerModal
        isOpen={showPipelineModal}
        onClose={() => setShowPipelineModal(false)}
        projectId={projectId}
        onPipelineComplete={(execution) => {
          toast.success(`Пайплайн "${execution.pipelineName}" завершён`);
          loadData();
        }}
      />

      {/* Approval Queue Panel */}
      {showApprovalPanel && (
        <div className={styles.approvalPanelContainer}>
          <ApprovalQueuePanel
            projectId={projectId}
            onApprovalHandled={(approvalId, approved) => {
              toast.success(approved ? 'Запрос утверждён' : 'Запрос отклонён');
              loadData();
            }}
          />
        </div>
      )}
      </div>
    </>
  );
};
