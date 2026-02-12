import React, { useEffect, useState } from 'react';
import {
  ArrowLeft,
  Plus,
  RefreshCw,
  ExternalLink,
  Trash2,
  Edit3,
  Play
} from 'lucide-react';
import { TestCaseProject, TestCaseSource, ChecklistDraft, TestCase } from '../types';
import * as api from '../api/testCaseApi';
import { StatusBadge } from '../components/StatusBadge';
import { useRouter } from '../../../hooks/useRouter';
import { useProjectId } from '../hooks/useTestCaseParams';
import sharedStyles from './styles/shared.module.css';
import styles from './ProjectDetailPage.module.css';

export const ProjectDetailPage: React.FC = () => {
  const projectId = useProjectId();
  const { navigate } = useRouter();

  const [project, setProject] = useState<TestCaseProject | null>(null);
  const [sources, setSources] = useState<TestCaseSource[]>([]);
  const [drafts, setDrafts] = useState<ChecklistDraft[]>([]);
  const [testCases, setTestCases] = useState<TestCase[]>([]);
  const [loading, setLoading] = useState(false);
  const [showImportModal, setShowImportModal] = useState(false);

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
      console.error('Failed to load project data:', error);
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
      console.error('Failed to import:', error);
    }
  };

  const handleGenerateDraft = async (sourceId: string) => {
    try {
      await api.generateDraft(sourceId, {});
      // Poll for updates
      setTimeout(loadData, 2000);
    } catch (error) {
      console.error('Failed to generate draft:', error);
    }
  };

  const handleArchiveProject = async () => {
    if (!projectId || !confirm('Вы уверены, что хотите архивировать этот проект?')) return;

    try {
      await api.archiveProject(projectId);
      navigate('/test-cases');
    } catch (error) {
      console.error('Failed to archive project:', error);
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
      <div className={styles.toolbar}>
        <div className={styles.headerLeft}>
          <button
            className={styles.backBtn}
            onClick={() => navigate('/test-cases')}
            aria-label="Назад"
          >
            <ArrowLeft size={20} />
          </button>
          <h1 className={styles.pageTitle}>{project.name}</h1>
          <StatusBadge status={project.status} />
        </div>
        <div className={styles.rightActions}>
          <button
            className={styles.actionBtn}
            onClick={() => setShowImportModal(true)}
          >
            <Plus size={16} />
            Импорт из Confluence
          </button>
          <button
            className={`${styles.actionBtn} ${styles.dangerBtn}`}
            onClick={handleArchiveProject}
          >
            <Trash2 size={16} />
            Архивировать
          </button>
        </div>
      </div>

      <div className={sharedStyles['page-container']}>
        {project.description && (
          <p className={styles['project-description']}>{project.description}</p>
        )}


      <section className={styles.section}>
        <h2 className={styles['section-title']}>Тест-кейсы</h2>
        <div className={styles['testcases-list']}>
          {testCases.map(tc => (
            <div
              key={tc.id}
              className={styles['testcase-card']}
              onClick={() => navigate(`/test-cases/${tc.id}`)}
            >
              <div className={styles['testcase-header']}>
                <h4>{tc.title}</h4>
                <StatusBadge status={tc.status} />
              </div>
              <div className={styles['testcase-meta']}>
                <StatusBadge status={tc.type} type="type" />
                <StatusBadge status={tc.priority} type="priority" />
                {tc.automated && <span className={styles['automated-badge']}>🤖 Автоматизирован</span>}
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
        <h2 className={styles['section-title']}>Черновики</h2>
        <div className={styles['drafts-list']}>
          {drafts.map(draft => (
            <div
              key={draft.id}
              className={styles['draft-card']}
              onClick={() => navigate(`/test-cases/drafts/${draft.id}`)}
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
                  <button
                    className={`${sharedStyles.btn} ${sharedStyles['btn-small']}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      navigate(`/test-cases/drafts/${draft.id}/edit`);
                    }}
                  >
                    <Edit3 size={14} />
                    Редактировать
                  </button>
                )}
                {draft.status === 'APPROVED' && (
                  <button
                    className={`${sharedStyles.btn} ${sharedStyles['btn-small']} ${sharedStyles['btn-primary']}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      handleGenerateDraft(draft.sourceId);
                    }}
                  >
                    <Play size={14} />
                    Сгенерировать тест-кейсы
                  </button>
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
        <h2 className={styles['section-title']}>Источники</h2>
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
              <button
                className={`${sharedStyles.btn} ${sharedStyles['btn-small']}`}
                onClick={() => handleGenerateDraft(source.id)}
              >
                <RefreshCw size={14} />
                Перегенерировать черновик
              </button>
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
                <button
                  type="button"
                  className={`${sharedStyles.btn} ${sharedStyles['btn-secondary']}`}
                  onClick={() => setShowImportModal(false)}
                >
                  Отмена
                </button>
                <button type="submit" className={`${sharedStyles.btn} ${sharedStyles['btn-primary']}`}>
                  Импортировать
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
      </div>
    </>
  );
};
