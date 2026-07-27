import React, { useCallback, useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Folder, Loader2, Plus } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button, Heading, SectionHeader, SidebarToggleButton } from '../../../components';
import { SidebarLayoutShell } from '../../../components/containers';
import { useRouter } from '../../../hooks/useRouter';
import * as testCaseApi from '../../tms/api/testCaseApi';
import { ProjectListSidebar } from '../../tms/components/ProjectListSidebar';
import { ProjectPanel } from '../../tms/components/ProjectPanel';
import { TestCaseProject } from '../../tms/types';
import { IssuesListContent } from '../components/IssuesListContent';
import { IssueFormModal } from '../components/IssueFormModal';
import { getIssueById } from '../api/issuesApi';
import styles from './IssuesPage.module.css';

export const IssuesPage: React.FC = () => {
    const queryClient = useQueryClient();
    const { navigate, pathname } = useRouter();

    const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);
    const [isIssueModalOpen, setIsIssueModalOpen] = useState(false);
    const [editIssueId, setEditIssueId] = useState<string | undefined>(undefined);
    const [isProjectPanelOpen, setIsProjectPanelOpen] = useState(false);
    const [projectPanelMode, setProjectPanelMode] = useState<'create' | 'edit'>('create');
    const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);
    const editIssueIdFromUrl = pathname.match(/^\/issues\/([a-f0-9-]+)\/edit$/i)?.[1];
    const isIssueEditRoute = Boolean(editIssueIdFromUrl);

    const { data: projects = [], isLoading } = useQuery({
        queryKey: ['testCaseProjects'],
        queryFn: testCaseApi.getProjects,
    });

    const { data: editingIssue, isLoading: isEditIssueLoading } = useQuery({
        queryKey: ['issue', editIssueIdFromUrl],
        queryFn: () => getIssueById(editIssueIdFromUrl!),
        enabled: isIssueEditRoute,
    });

    const getProjectIdFromUrl = useCallback((): string | null => {
        const match = pathname.match(/\/issues\/projects\/([a-f0-9-]+)/i);
        return match ? match[1] : null;
    }, [pathname]);

    const archiveProjectMutation = useMutation({
        mutationFn: testCaseApi.archiveProject,
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            toast.success('Проект архивирован');
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при архивировании проекта: ${error.message}`);
        }
    });

    const unarchiveProjectMutation = useMutation({
        mutationFn: testCaseApi.unarchiveProject,
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            toast.success('Проект восстановлен');
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при восстановлении проекта: ${error.message}`);
        }
    });

    useEffect(() => {
        const urlProjectId = getProjectIdFromUrl();

        if (editIssueIdFromUrl) {
            if (editingIssue?.projectId && projects.some(project => project.id === editingIssue.projectId)) {
                if (selectedProjectId !== editingIssue.projectId) {
                    setSelectedProjectId(editingIssue.projectId);
                }
            }
            return;
        }

        if (urlProjectId && projects.some(project => project.id === urlProjectId)) {
            if (selectedProjectId !== urlProjectId) {
                setSelectedProjectId(urlProjectId);
            }
            return;
        }

        if (projects.length > 0 && !selectedProjectId) {
            const activeProject = projects.find(project => project.status === 'ACTIVE');
            setSelectedProjectId(activeProject?.id || projects[0].id);
        }
    }, [editIssueIdFromUrl, editingIssue?.projectId, getProjectIdFromUrl, projects, selectedProjectId]);

    useEffect(() => {
        if (selectedProjectId && !pathname.includes('/issues/projects/') && !isIssueEditRoute) {
            navigate(`/issues/projects/${selectedProjectId}`);
        }
    }, [isIssueEditRoute, navigate, pathname, selectedProjectId]);

    useEffect(() => {
        if (editIssueIdFromUrl) {
            setEditIssueId(editIssueIdFromUrl);
            setIsIssueModalOpen(true);
        } else if (editIssueId) {
            setEditIssueId(undefined);
            setIsIssueModalOpen(false);
        }
    }, [editIssueId, editIssueIdFromUrl]);

    const handleCreateIssue = useCallback(() => {
        setEditIssueId(undefined);
        setIsIssueModalOpen(true);
    }, []);

    const handleEditIssue = useCallback((issueId: string) => {
        navigate(`/issues/${issueId}/edit`);
    }, [navigate]);

    const handleCloseIssueModal = useCallback(() => {
        setIsIssueModalOpen(false);
        setEditIssueId(undefined);

        if (isIssueEditRoute) {
            const projectId = selectedProjectId || editingIssue?.projectId;
            navigate(projectId ? `/issues/projects/${projectId}` : '/issues');
        }
    }, [editingIssue?.projectId, isIssueEditRoute, navigate, selectedProjectId]);

    const handleSelectProject = useCallback((projectId: string) => {
        setSelectedProjectId(projectId);
        navigate(`/issues/projects/${projectId}`);
    }, [navigate]);

    const handleCreateProject = useCallback(() => {
        setProjectPanelMode('create');
        setEditingProject(null);
        setIsProjectPanelOpen(true);
    }, []);

    const handleEditProject = useCallback((project: TestCaseProject) => {
        setProjectPanelMode('edit');
        setEditingProject(project);
        setIsProjectPanelOpen(true);
    }, []);

    const renderNoProjectSelected = () => (
        <div className={styles.noSelection}>
            <Folder size={48} className={styles.noSelectionIcon} />
            <p>Выберите проект из бокового меню.</p>
        </div>
    );

    const renderNoProjectsState = () => (
        <div className={styles.noProjectsContent}>
            <Folder size={64} className={styles.noProjectsIcon} />
            <h3>Нет проектов</h3>
            <p>Создайте проект сначала, затем управляйте задачами внутри него.</p>
            <button
                className={styles.primaryButton}
                onClick={handleCreateProject}
            >
                <Plus size={16} />
                Создать проект
            </button>
        </div>
    );

    return (
        <div className={styles.pageWrapper}>
            <SidebarLayoutShell
                header={(
                    <SectionHeader
                        className={styles.pageHeader}
                        isPageHeader
                        icon={<SidebarToggleButton sidebarLabel="список проектов" />}
                        title={<Heading level={2}>Задачи</Heading>}
                        actions={selectedProjectId && !isLoading ? (
                            <Button variant="primary" icon={<Plus size={16} />} onClick={handleCreateIssue}>
                                Создать задачу
                            </Button>
                        ) : undefined}
                    />
                )}
                sidebar={(
                    <ProjectListSidebar
                        currentProjectId={selectedProjectId}
                        projectHrefBase="/issues/projects"
                        onSelectProject={handleSelectProject}
                        onEditProject={handleEditProject}
                        onArchiveProject={(projectId) => archiveProjectMutation.mutate(projectId)}
                        onUnarchiveProject={(projectId) => unarchiveProjectMutation.mutate(projectId)}
                    />
                )}
                persistenceKey="issues-project-list"
                workspaceClassName={styles.layout}
            >
                    {isLoading ? (
                        <div className={styles.loadingState}>
                            <Loader2 className={styles.spinner} size={32} />
                            <span>Загрузка проектов...</span>
                        </div>
                    ) : projects.length === 0 ? (
                        renderNoProjectsState()
                    ) : selectedProjectId ? (
                        <IssuesListContent
                            projectId={selectedProjectId}
                            onCreateIssue={handleCreateIssue}
                            onEditIssue={handleEditIssue}
                        />
                    ) : isIssueEditRoute && isEditIssueLoading ? (
                        <div className={styles.loadingState}>
                            <Loader2 className={styles.spinner} size={32} />
                            <span>Загрузка задачи...</span>
                        </div>
                    ) : (
                        renderNoProjectSelected()
                    )}
            </SidebarLayoutShell>

            <IssueFormModal
                isOpen={isIssueModalOpen}
                onClose={handleCloseIssueModal}
                projectId={selectedProjectId}
                editIssueId={editIssueId}
            />

            <ProjectPanel
                isOpen={isProjectPanelOpen}
                onClose={() => {
                    setIsProjectPanelOpen(false);
                    setEditingProject(null);
                }}
                mode={projectPanelMode}
                project={editingProject}
            />
        </div>
    );
};
