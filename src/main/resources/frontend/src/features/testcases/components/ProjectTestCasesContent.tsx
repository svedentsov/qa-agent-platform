import React, { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Plus, RefreshCw, ExternalLink, Edit3, Play, Loader2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { StatusBadge } from './StatusBadge';
import { useRouter } from '../../../hooks/useRouter';
import styles from './ProjectTestCasesContent.module.css';

interface ProjectTestCasesContentProps {
    projectId: string;
}

export const ProjectTestCasesContent: React.FC<ProjectTestCasesContentProps> = ({ projectId }) => {
    const { navigate } = useRouter();
    const queryClient = useQueryClient();
    const [showImportModal, setShowImportModal] = useState(false);

    // Fetch project data
    const { data: project, isLoading: isProjectLoading } = useQuery({
        queryKey: ['testCaseProject', projectId],
        queryFn: () => api.getProject(projectId),
        enabled: !!projectId,
    });

    // Fetch test cases
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    // Fetch drafts
    const { data: drafts = [], isLoading: isDraftsLoading } = useQuery({
        queryKey: ['checklistDrafts', projectId],
        queryFn: () => api.getDraftsByProject(projectId),
        enabled: !!projectId,
    });

    // Fetch sources
    const { data: sources = [], isLoading: isSourcesLoading } = useQuery({
        queryKey: ['testCaseSources', projectId],
        queryFn: () => api.getSourcesByProject(projectId),
        enabled: !!projectId,
    });

    const handleImportFromConfluence = async (e: React.FormEvent<HTMLFormElement>) => {
        e.preventDefault();
        const formData = new FormData(e.currentTarget);

        try {
            await api.importFromConfluence({
                projectId,
                confluenceUrl: formData.get('confluenceUrl') as string,
                confluencePageId: formData.get('confluencePageId') as string || undefined,
                title: formData.get('title') as string || undefined
            });
            setShowImportModal(false);
            queryClient.invalidateQueries({ queryKey: ['testCaseSources', projectId] });
            queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
        } catch (error) {
            console.error('Failed to import:', error);
        }
    };

    const handleGenerateDraft = async (sourceId: string) => {
        try {
            await api.generateDraft(sourceId, {});
            setTimeout(() => {
                queryClient.invalidateQueries({ queryKey: ['checklistDrafts', projectId] });
            }, 2000);
        } catch (error) {
            console.error('Failed to generate draft:', error);
        }
    };

    const isLoading = isProjectLoading || isTestCasesLoading || isDraftsLoading || isSourcesLoading;

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <Loader2 className={styles.spinner} size={32} />
                <span>Загрузка...</span>
            </div>
        );
    }

    if (!project) {
        return (
            <div className={styles.emptyState}>
                <p>Проект не найден</p>
            </div>
        );
    }

    return (
        <div className={styles.container}>
            {/* Page Header - like KnowledgeBasePage */}
            <div className={styles.pageHeader}>
                <h1 className={styles.pageTitle}>Тест-кейсы</h1>
                <div className={styles.pageHeaderActions}>
                    <button
                        className={styles.primaryBtn}
                        onClick={() => setShowImportModal(true)}
                    >
                        <Plus size={16} />
                        Импорт из Confluence
                    </button>
                </div>
            </div>

            {/* Project Info Header */}
            <div className={styles.projectHeader}>
                <div className={styles.projectHeaderLeft}>
                    <h2 className={styles.projectName}>{project.name}</h2>
                    <StatusBadge status={project.status} />
                </div>
            </div>

            {project.description && (
                <p className={styles.description}>{project.description}</p>
            )}

            {/* Content Sections */}
            <div className={styles.content}>
                {/* Test Cases Section */}
                <section className={styles.section}>
                    <h3 className={styles.sectionTitle}>Тест-кейсы ({testCases.length})</h3>
                    <div className={styles.testCasesList}>
                        {testCases.map(tc => (
                            <div
                                key={tc.id}
                                className={styles.testCaseCard}
                                onClick={() => navigate(`/test-cases/${tc.id}`)}
                            >
                                <div className={styles.testCaseHeader}>
                                    <h4 className={styles.testCaseTitle}>{tc.title}</h4>
                                    <StatusBadge status={tc.status} />
                                </div>
                                <div className={styles.testCaseMeta}>
                                    <StatusBadge status={tc.type} type="type" />
                                    <StatusBadge status={tc.priority} type="priority" />
                                    {tc.automated && <span className={styles.automatedBadge}>🤖 Автоматизирован</span>}
                                </div>
                                <p className={styles.testCasePreview}>
                                    {tc.steps.slice(0, 2).join(' → ')}...
                                </p>
                            </div>
                        ))}
                        {testCases.length === 0 && (
                            <div className={styles.emptySection}>
                                <p>Нет тест-кейсов. Создайте из черновика или добавьте вручную.</p>
                            </div>
                        )}
                    </div>
                </section>

                {/* Drafts Section */}
                {drafts.length > 0 && (
                    <section className={styles.section}>
                        <h3 className={styles.sectionTitle}>Черновики ({drafts.length})</h3>
                        <div className={styles.draftsList}>
                            {drafts.map(draft => (
                                <div
                                    key={draft.id}
                                    className={styles.draftCard}
                                    onClick={() => navigate(`/test-cases/drafts/${draft.id}`)}
                                >
                                    <div className={styles.draftHeader}>
                                        <span className={styles.draftId}>Черновик #{draft.id.slice(0, 8)}</span>
                                        <StatusBadge status={draft.status} />
                                    </div>
                                    <div className={styles.draftStats}>
                                        <span>{draft.draftItems.length} пунктов</span>
                                        {draft.humanReviewed && <span>✓ Проверено</span>}
                                    </div>
                                    <div className={styles.draftActions}>
                                        {draft.status === 'DRAFT' && (
                                            <button
                                                className={styles.smallBtn}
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
                                                className={`${styles.smallBtn} ${styles.primaryBtn}`}
                                                onClick={(e) => {
                                                    e.stopPropagation();
                                                    handleGenerateDraft(draft.sourceId);
                                                }}
                                            >
                                                <Play size={14} />
                                                Сгенерировать
                                            </button>
                                        )}
                                    </div>
                                </div>
                            ))}
                        </div>
                    </section>
                )}

                {/* Sources Section */}
                {sources.length > 0 && (
                    <section className={styles.section}>
                        <h3 className={styles.sectionTitle}>Источники ({sources.length})</h3>
                        <div className={styles.sourcesList}>
                            {sources.map(source => (
                                <div key={source.id} className={styles.sourceCard}>
                                    <div className={styles.sourceHeader}>
                                        <h4>{source.title}</h4>
                                        <span className={styles.sourceType}>{source.sourceType}</span>
                                    </div>
                                    {source.confluenceUrl && (
                                        <a
                                            href={source.confluenceUrl}
                                            target="_blank"
                                            rel="noopener noreferrer"
                                            className={styles.sourceLink}
                                        >
                                            <ExternalLink size={14} />
                                            Открыть в Confluence
                                        </a>
                                    )}
                                    <button
                                        className={styles.smallBtn}
                                        onClick={() => handleGenerateDraft(source.id)}
                                    >
                                        <RefreshCw size={14} />
                                        Перегенерировать
                                    </button>
                                </div>
                            ))}
                        </div>
                    </section>
                )}
            </div>

            {/* Import Modal */}
            {showImportModal && (
                <div className={styles.modalOverlay} onClick={() => setShowImportModal(false)}>
                    <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                        <h2>Импорт из Confluence</h2>
                        <form onSubmit={handleImportFromConfluence}>
                            <div className={styles.formGroup}>
                                <label htmlFor="title">Название</label>
                                <input
                                    type="text"
                                    id="title"
                                    name="title"
                                    placeholder="Например: User Story - Авторизация"
                                />
                            </div>
                            <div className={styles.formGroup}>
                                <label htmlFor="confluenceUrl">URL страницы *</label>
                                <input
                                    type="url"
                                    id="confluenceUrl"
                                    name="confluenceUrl"
                                    required
                                    placeholder="https://wiki.company.com/pages/viewpage.action?pageId=12345"
                                />
                            </div>
                            <div className={styles.formGroup}>
                                <label htmlFor="confluencePageId">Page ID</label>
                                <input
                                    type="text"
                                    id="confluencePageId"
                                    name="confluencePageId"
                                    placeholder="12345"
                                />
                            </div>
                            <div className={styles.modalActions}>
                                <button
                                    type="button"
                                    className={styles.secondaryBtn}
                                    onClick={() => setShowImportModal(false)}
                                >
                                    Отмена
                                </button>
                                <button type="submit" className={styles.primaryBtn}>
                                    Импортировать
                                </button>
                            </div>
                        </form>
                    </div>
                </div>
            )}
        </div>
    );
};
