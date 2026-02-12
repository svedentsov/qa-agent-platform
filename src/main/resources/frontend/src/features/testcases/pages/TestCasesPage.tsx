import React, { useState, useEffect, useCallback } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Folder, Loader2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import { ProjectListSidebar } from '../components/ProjectListSidebar';
import { ProjectTestCasesContent } from '../components/ProjectTestCasesContent';
import { ProjectPanel } from '../components/ProjectPanel';
import { TestCaseProject } from '../types';
import { usePageTitleStore } from '../../../state/usePageTitleStore';
import styles from './TestCasesPage.module.css';

export const TestCasesPage: React.FC = () => {
    const setToolbar = usePageTitleStore((state) => state.setToolbar);
    const queryClient = useQueryClient();

    // Selected project state
    const [selectedProjectId, setSelectedProjectId] = useState<string | null>(null);

    // Panel state
    const [isPanelOpen, setIsPanelOpen] = useState(false);
    const [panelMode, setPanelMode] = useState<'create' | 'edit'>('create');
    const [editingProject, setEditingProject] = useState<TestCaseProject | null>(null);

    // Fetch projects
    const { data: projects = [], isLoading } = useQuery({
        queryKey: ['testCaseProjects'],
        queryFn: api.getProjects,
    });

    // Auto-select first project when projects loaded and no selection
    useEffect(() => {
        if (projects.length > 0 && !selectedProjectId) {
            // Try to find active project first
            const activeProject = projects.find(p => p.status === 'ACTIVE');
            setSelectedProjectId(activeProject?.id || projects[0].id);
        }
    }, [projects, selectedProjectId]);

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
        setSelectedProjectId(projectId);
    };

    const renderEmptyState = () => (
        <div className={styles.emptyState}>
            <Folder size={64} className={styles.emptyIcon} />
            <h3>Нет проектов</h3>
            <p>Создайте первый проект для управления тест-кейсами</p>
            <button
                className={styles.emptyButton}
                onClick={handleCreateProject}
            >
                Создать проект
            </button>
        </div>
    );

    const renderNoSelection = () => (
        <div className={styles.noSelection}>
            <Folder size={48} className={styles.noSelectionIcon} />
            <p>Выберите проект из списка слева</p>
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

    if (projects.length === 0) {
        return (
            <div className={styles.pageWrapper}>
                {renderEmptyState()}
                <ProjectPanel
                    isOpen={isPanelOpen}
                    onClose={() => setIsPanelOpen(false)}
                    mode={panelMode}
                    project={editingProject}
                />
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
                    onCreateProject={handleCreateProject}
                    onEditProject={handleEditProject}
                    onArchiveProject={handleArchiveProject}
                    onUnarchiveProject={handleUnarchiveProject}
                />

                {/* Right Content - Test Cases */}
                <div className={styles.content}>
                    {selectedProjectId ? (
                        <ProjectTestCasesContent projectId={selectedProjectId} />
                    ) : (
                        renderNoSelection()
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
