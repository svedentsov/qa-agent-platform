import React, { useRef, useCallback, useLayoutEffect, RefObject, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { TestCaseProject } from '../types';
import { useTestCasesStore } from '../useTestCasesStore';
import { ProjectListItem } from './ProjectListItem';
import { SearchInput } from '../../../components/SearchInput';
import { Plus, Loader2 } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ProjectListSidebar.module.css';

interface ProjectListSidebarProps {
    currentProjectId: string | null;
    onSelectProject: (projectId: string) => void;
    onCreateProject: () => void;
    onEditProject: (project: TestCaseProject) => void;
    onArchiveProject: (projectId: string) => void;
    onUnarchiveProject: (projectId: string) => void;
}

const useScrollDetection = (ref: RefObject<HTMLElement>): boolean => {
    const [isScrollable, setIsScrollable] = React.useState(false);
    useLayoutEffect(() => {
        const element = ref.current;
        if (!element) return;
        const checkForScroll = () => setIsScrollable(element.scrollHeight > element.clientHeight);
        const resizeObserver = new ResizeObserver(checkForScroll);
        resizeObserver.observe(element);
        checkForScroll();
        return () => resizeObserver.disconnect();
    }, [ref]);
    return isScrollable;
};

export const ProjectListSidebar: React.FC<ProjectListSidebarProps> = ({
    currentProjectId,
    onSelectProject,
    onCreateProject,
    onEditProject,
    onArchiveProject,
    onUnarchiveProject,
}) => {
    const { searchTerm, setSearchTerm } = useTestCasesStore();
    const queryClient = useQueryClient();
    const contentRef = useRef<HTMLDivElement>(null);
    const navListRef = useRef<HTMLUListElement>(null);
    const isContentScrollable = useScrollDetection(contentRef);

    // Fetch projects
    const { data: projects = [], isLoading } = useQuery({
        queryKey: ['testCaseProjects'],
        queryFn: api.getProjects,
    });

    // Delete project mutation
    const deleteMutation = useMutation({
        mutationFn: api.deleteProject,
        onSuccess: () => {
            toast.success('Проект удален');
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка: ${error.message}`);
        },
    });

    // Filter projects based on search term
    const filteredProjects = useMemo(() => {
        if (!searchTerm.trim()) return projects;
        const term = searchTerm.toLowerCase();
        return projects.filter(
            (p: TestCaseProject) =>
                p.name.toLowerCase().includes(term) ||
                (p.description && p.description.toLowerCase().includes(term))
        );
    }, [projects, searchTerm]);

    const handleDeleteProject = useCallback((projectId: string) => {
        const project = projects.find(p => p.id === projectId);
        if (project && confirm(`Удалить проект "${project.name}"? Это действие нельзя отменить.`)) {
            deleteMutation.mutate(projectId);
        }
    }, [projects, deleteMutation]);

    const handleArchiveProject = useCallback((projectId: string) => {
        const project = projects.find(p => p.id === projectId);
        if (project && confirm(`Архивировать проект "${project.name}"?`)) {
            onArchiveProject(projectId);
        }
    }, [projects, onArchiveProject]);

    const handleUnarchiveProject = useCallback((projectId: string) => {
        const project = projects.find(p => p.id === projectId);
        if (project && confirm(`Вернуть проект "${project.name}" из архива?`)) {
            onUnarchiveProject(projectId);
        }
    }, [projects, onUnarchiveProject]);

    const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

    return (
        <nav className={sidebarClasses}>
            <div className={styles.sidebarTop}>
                <div className={styles.sectionHeader}>
                    <h3 className={styles.sectionTitle}>Проекты</h3>
                    <Tooltip content="Создать проект" position="bottom">
                        <button
                            onClick={onCreateProject}
                            className={styles.addProjectButton}
                            aria-label="Создать новый проект"
                        >
                            <Plus size={20} strokeWidth={2.5} />
                        </button>
                    </Tooltip>
                </div>

                <SearchInput
                    value={searchTerm}
                    onChange={setSearchTerm}
                    placeholder="Поиск проектов..."
                    aria-label="Поиск проектов"
                    isAlwaysHighlighted={!!searchTerm}
                />
            </div>

            <div ref={contentRef} className={`${styles.sidebarContent} customScrollbar`}>
                {isLoading && (
                    <div className={styles.centered}>
                        <Loader2 className={styles.spinner} size={24} />
                    </div>
                )}

                {!isLoading && filteredProjects.length === 0 && (
                    <div className={styles.emptyState}>
                        <small>{searchTerm ? 'Проекты не найдены.' : 'Нет проектов.'}</small>
                    </div>
                )}

                {!isLoading && filteredProjects.length > 0 && (
                    <div className={styles.navListWrapper}>
                        <ul ref={navListRef} className={styles.navList}>
                            {filteredProjects.map(project => (
                                <li key={project.id} data-highlight-id={project.id}>
                                    <ProjectListItem
                                        project={project}
                                        isActive={project.id === currentProjectId}
                                        onNavigate={onSelectProject}
                                        onEdit={() => onEditProject(project)}
                                        onArchive={() => handleArchiveProject(project.id)}
                                        onUnarchive={() => handleUnarchiveProject(project.id)}
                                        onDelete={() => handleDeleteProject(project.id)}
                                    />
                                </li>
                            ))}
                        </ul>
                    </div>
                )}
            </div>
        </nav>
    );
};
