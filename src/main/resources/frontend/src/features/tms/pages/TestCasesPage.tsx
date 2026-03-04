import React, { useState, useEffect, useCallback } from 'react';
import { useQuery, useQueryClient, useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Folder, Loader2, Plus } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { ProjectListSidebar } from '../components/ProjectListSidebar';
import { ProjectTestCasesContent } from '../components/ProjectTestCasesContent';
import { ProjectPanel } from '../components/ProjectPanel';
import { TestCaseProject } from '../types';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import { useRouter } from '../../../hooks/useRouter';
import { useTestCasesStore } from '../useTestCasesStore';
import styles from './TestCasesPage.module.css';

export const TestCasesPage: React.FC = () => {
    const setToolbar = usePageTitleStore((state) => state.setToolbar);
    const queryClient = useQueryClient();
    const { navigate, pathname } = useRouter();

    // Use global store for selected project, initialize from URL if not set
    const selectedProjectId = useTestCasesStore((state) => state.selectedProjectId);
    const setSelectedProjectId = useTestCasesStore((state) => state.setSelectedProjectId);

    // Extract projectId from URL if present (e.g., /tms/projects/{projectId})
    const getProjectIdFromUrl = (): string | null => {
        const match = pathname.match(/\/tms\/projects\/([a-f0-9-]+)/i);
        return match ? match[1] : null;
    };

    // Project panel state
    const [isPanelOpen, setIsPanelOpen] = useState(false);
    const [panelMode, setPanelMode] = useState<'create' | 'edit'>('create');
    const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);

    // Fetch projects
    const { data: projects = [], isLoading } = useQuery({
        queryKey: ['testCaseProjects'],
        queryFn: api.getProjects,
    });

    // Quick create project mutation
    const createProjectMutation = useMutation({
        mutationFn: api.createProjectQuick,
        onSuccess: (newProject) => {
            toast.success('Проект создан');
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            // Переходим к созданному проекту
            setSelectedProjectId(newProject.id);
            navigate(`/tms/projects/${newProject.id}`);
        },
        onError: (error: Error) => {
            toast.error(`Ошибка создания проекта: ${error.message}`);
        },
    });

    // Handler for quick project creation
    const handleQuickCreateProject = useCallback(() => {
        createProjectMutation.mutate();
    }, [createProjectMutation]);

    // Set project from URL or auto-select first project when projects loaded
    useEffect(() => {
        const urlProjectId = getProjectIdFromUrl();
        
        // If URL contains projectId, use it
        if (urlProjectId && projects.some(p => p.id === urlProjectId)) {
            if (selectedProjectId !== urlProjectId) {
                setSelectedProjectId(urlProjectId);
            }
            return;
        }
        
        // Otherwise auto-select first project if no selection
        if (projects.length > 0 && !selectedProjectId) {
            // Try to find active project first
            const activeProject = projects.find(p => p.status === 'ACTIVE');
            setSelectedProjectId(activeProject?.id || projects[0].id);
        }
    }, [projects, selectedProjectId, pathname]);

    // Clear toolbar (we don't need it since we have sidebar)
    useEffect(() => {
        setToolbar(null);
        return () => setToolbar(null);
    }, [setToolbar]);

    const handleCreateProject = () => {
        setPanelMode('create');
        setEditingProject(null);
        setIsPanelOpen(true);
    };

    const handleEditProject = (project: TestCaseProject) => {
        setEditingProject(project);
        setPanelMode('edit');
        setIsPanelOpen(true);
    };

    const handleArchiveProject = useCallback(async (projectId: string) => {
        try {
            await api.archiveProject(projectId);
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        } catch (error) {
            console.error('Failed to archive project:', error);
        }
    }, [queryClient]);

    const handleUnarchiveProject = useCallback(async (projectId: string) => {
        try {
            await api.unarchiveProject(projectId);
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        } catch (error) {
            console.error('Failed to unarchive project:', error);
        }
    }, [queryClient]);

    const handleSelectProject = (projectId: string) => {
        const isSameProject = selectedProjectId === projectId;
        
        // Always navigate to project with tab=list (even if same project)
        navigate(`/tms/projects/${projectId}?tab=list`);
        
        // Only update store if different project
        if (!isSameProject) {
            setSelectedProjectId(projectId);
        }
    };

    // Update URL when project is auto-selected
    useEffect(() => {
        if (selectedProjectId && !pathname.includes('/tms/projects/')) {
            navigate(`/tms/projects/${selectedProjectId}`);
        }
    }, [selectedProjectId, pathname, navigate]);

    // Navigate to unified test case editor
    const handleOpenTestCaseEditor = (testCaseId?: string) => {
        if (testCaseId) {
            // Edit existing test case
            navigate(`/tms/${testCaseId}/edit`);
        } else if (selectedProjectId) {
            // Create new test case
            navigate(`/tms/new?projectId=${selectedProjectId}`);
        }
    };

    const renderNoProjectSelected = () => (
        <div className={styles.noSelection}>
            <Folder size={48} className={styles.noSelectionIcon} />
            <p>Выберите проект из списка слева</p>
        </div>
    );

    const renderNoProjectsEmptyState = () => (
        <div className={styles.noProjectsContent}>
            <Folder size={64} className={styles.noProjectsIcon} />
            <h3>Нет проектов</h3>
            <p>Создайте первый проект для управления тест-кейсами</p>
            <button
                className={styles.primaryButton}
                onClick={handleCreateProject}
            >
                <Plus size={16} />
                Создать проект
            </button>
        </div>
    );

    if (isLoading) {
        return (
            <div className={styles.pageWrapper}>
                <div className={styles.loadingState}>
                    <Loader2 className={styles.spinner} size={32} />
                    <span>Загрузка проектов...</span>
                </div>
            </div>
        );
    }

    return (
        <div className={styles.pageWrapper}>
            <div className={styles.layout}>
                {/* Left Sidebar - Project List */}
                <ProjectListSidebar
                    currentProjectId={selectedProjectId}
                    onSelectProject={handleSelectProject}
                    onEditProject={handleEditProject}
                    onArchiveProject={handleArchiveProject}
                    onUnarchiveProject={handleUnarchiveProject}
                />

                {/* Right Content - Test Cases List */}
                <div className={styles.content}>
                    {projects.length === 0 ? (
                        renderNoProjectsEmptyState()
                    ) : selectedProjectId ? (
                        <ProjectTestCasesContent
                            projectId={selectedProjectId}
                            onEditTestCase={handleOpenTestCaseEditor}
                            onCreateTestCase={() => handleOpenTestCaseEditor()}
                        />
                    ) : (
                        renderNoProjectSelected()
                    )}
                </div>
            </div>

            {/* Project Panel */}
            <ProjectPanel
                isOpen={isPanelOpen}
                onClose={() => {
                    setIsPanelOpen(false);
                    setEditingProject(null);
                }}
                mode={panelMode}
                project={editingProject}
            />
        </div>
    );
};
