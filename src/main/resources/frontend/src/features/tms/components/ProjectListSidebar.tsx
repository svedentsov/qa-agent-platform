import React, { useRef, useCallback, useLayoutEffect, RefObject, useState, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { TestCaseProject } from '../types';
import { useTestCasesStore } from '../useTestCasesStore';
import { ProjectListItem } from './ProjectListItem';
import { SearchInput } from '../../../components/SearchInput';
import { Plus, Loader2 } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { Heading } from '../../../components/elements';
import { useRouter } from '../../../hooks/useRouter';
import styles from './ProjectListSidebar.module.css';

interface ProjectListSidebarProps {
    currentProjectId: string | null;
    projectHrefBase?: string;
    onSelectProject: (projectId: string) => void;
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
    projectHrefBase = '/tms/projects',
    onSelectProject,
    onEditProject,
    onArchiveProject,
    onUnarchiveProject,
}) => {
    const { searchTerm, setSearchTerm } = useTestCasesStore();
    const queryClient = useQueryClient();
    const contentRef = useRef<HTMLDivElement>(null);
    const navListRef = useRef<HTMLUListElement>(null);
    const isContentScrollable = useScrollDetection(contentRef);
    const { navigate } = useRouter();

    const { data: projects = [], isLoading } = useQuery({
        queryKey: ['testCaseProjects'],
        queryFn: api.getProjects,
    });

    const createProjectMutation = useMutation({
        mutationFn: api.createProjectQuick,
        onSuccess: (newProject) => {
            toast.success('Проект создан');
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
            navigate(`${projectHrefBase}/${newProject.id}`);
        },
        onError: (error: Error) => {
            toast.error(`Ошибка создания проекта: ${error.message}`);
        },
    });

    const handleCreateProject = useCallback(() => {
        createProjectMutation.mutate();
    }, [createProjectMutation]);

    const [draggedIndex, setDraggedIndex] = useState<number | null>(null);
    const [dragOverIndex, setDragOverIndex] = useState<number | null>(null);
    const [isDragging, setIsDragging] = useState(false);
    const [orderedProjects, setOrderedProjects] = useState<TestCaseProject[]>(() => [...projects]);
    const prevProjectsDataRef = useRef<string>('');

    React.useEffect(() => {
        const projectsDataKey = projects
            .map(project => `${project.id}:${project.totalTestCases}:${project.activeTestCases}:${project.draftTestCases}:${project.updatedAt}`)
            .sort()
            .join('|');

        if (projectsDataKey !== prevProjectsDataRef.current ||
            (projects.length > 0 && orderedProjects.length === 0)) {
            prevProjectsDataRef.current = projectsDataKey;

            if (orderedProjects.length > 0 && projects.length === orderedProjects.length) {
                const projectsMap = new Map(projects.map(project => [project.id, project]));
                const updatedOrdered = orderedProjects.map(project => projectsMap.get(project.id) || project);
                setOrderedProjects(updatedOrdered);
            } else {
                setOrderedProjects([...projects]);
            }
        }
    }, [orderedProjects, projects]);

    const displayProjects = useMemo(() => {
        const source = orderedProjects.length > 0 ? orderedProjects : projects;

        if (searchTerm.trim()) {
            return source.filter(
                project =>
                    project.name.toLowerCase().includes(searchTerm.toLowerCase()) ||
                    (project.description && project.description.toLowerCase().includes(searchTerm.toLowerCase()))
            );
        }

        return source;
    }, [orderedProjects, projects, searchTerm]);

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

    const lastReorderRef = useRef<string>('');

    const reorderMutation = useMutation({
        mutationFn: async (projectIds: string[]) => {
            const requestKey = projectIds.join(',');
            if (lastReorderRef.current === requestKey) {
                return;
            }

            lastReorderRef.current = requestKey;
            await api.reorderProjects(projectIds);
        },
        onSuccess: () => {
            lastReorderRef.current = '';
            toast.success('Порядок проектов сохранен');
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: any) => {
            lastReorderRef.current = '';
            const message = error?.responseBody?.message || error?.message || 'Неизвестная ошибка';
            toast.error(`Ошибка сохранения порядка: ${message}`);
        },
    });

    const handleDragStart = useCallback((e: React.DragEvent, index: number) => {
        setDraggedIndex(index);
        setIsDragging(true);
        e.dataTransfer.effectAllowed = 'move';
        e.dataTransfer.setData('text/plain', index.toString());
    }, []);

    const handleDragOver = useCallback((e: React.DragEvent, index: number) => {
        e.preventDefault();
        e.dataTransfer.dropEffect = 'move';
        if (draggedIndex !== null && draggedIndex !== index) {
            setDragOverIndex(index);
        }
    }, [draggedIndex]);

    const handleDragEnter = useCallback((e: React.DragEvent, index: number) => {
        e.preventDefault();
        if (draggedIndex !== null && draggedIndex !== index) {
            setDragOverIndex(index);
        }
    }, [draggedIndex]);

    const handleDragLeave = useCallback((e: React.DragEvent) => {
        const relatedTarget = e.relatedTarget as HTMLElement;
        if (!relatedTarget || !e.currentTarget.contains(relatedTarget)) {
            setDragOverIndex(null);
        }
    }, []);

    const handleDrop = useCallback((e: React.DragEvent, dropIndex: number) => {
        e.preventDefault();
        if (draggedIndex === null || draggedIndex === dropIndex) {
            setDraggedIndex(null);
            setDragOverIndex(null);
            setIsDragging(false);
            return;
        }

        const newOrdered = [...orderedProjects];
        const [draggedItem] = newOrdered.splice(draggedIndex, 1);
        newOrdered.splice(dropIndex, 0, draggedItem);

        setOrderedProjects(newOrdered);
        setDraggedIndex(null);
        setDragOverIndex(null);
        setIsDragging(false);

        reorderMutation.mutate(newOrdered.map(project => project.id));
    }, [draggedIndex, orderedProjects, reorderMutation]);

    const handleDragEnd = useCallback(() => {
        setDraggedIndex(null);
        setDragOverIndex(null);
        setIsDragging(false);
    }, []);

    const handleDeleteProject = useCallback((projectId: string) => {
        const project = projects.find(item => item.id === projectId);
        if (project && confirm(`Удалить проект "${project.name}"? Это действие нельзя отменить.`)) {
            deleteMutation.mutate(projectId);
        }
    }, [deleteMutation, projects]);

    const handleArchiveProject = useCallback((projectId: string) => {
        const project = projects.find(item => item.id === projectId);
        if (project && confirm(`Архивировать проект "${project.name}"?`)) {
            onArchiveProject(projectId);
        }
    }, [onArchiveProject, projects]);

    const handleUnarchiveProject = useCallback((projectId: string) => {
        const project = projects.find(item => item.id === projectId);
        if (project && confirm(`Вернуть проект "${project.name}" из архива?`)) {
            onUnarchiveProject(projectId);
        }
    }, [onUnarchiveProject, projects]);

    const sidebarClasses = `${styles.sidebar} ${isContentScrollable ? styles.isScrollable : ''}`;

    return (
        <nav className={sidebarClasses}>
            <div className={styles.sidebarTop}>
                <div className={styles.sectionHeader}>
                    <Heading level={3} className={styles.sectionTitle}>Проекты</Heading>
                    <Tooltip content="Создать проект" position="bottom">
                        <button
                            onClick={handleCreateProject}
                            className={styles.addProjectButton}
                            aria-label="Создать новый проект"
                            disabled={createProjectMutation.isPending}
                        >
                            {createProjectMutation.isPending ? (
                                <Loader2 size={20} className={styles.spinner} />
                            ) : (
                                <Plus size={20} strokeWidth={2.5} />
                            )}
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

                {!isLoading && displayProjects.length === 0 && (
                    <div className={styles.emptyState}>
                        <small>{searchTerm ? 'Проекты не найдены.' : 'Нет проектов.'}</small>
                    </div>
                )}

                {!isLoading && displayProjects.length > 0 && (
                    <div className={styles.navListWrapper}>
                        <ul
                            ref={navListRef}
                            className={`${styles.navList} ${isDragging ? styles.dragging : ''}`}
                            onDragOver={(e) => {
                                e.preventDefault();
                                e.dataTransfer.dropEffect = 'move';
                            }}
                            onDragLeave={handleDragLeave}
                            onDrop={(e) => {
                                e.preventDefault();
                                handleDrop(e, displayProjects.length);
                            }}
                        >
                            {displayProjects.map((project, index) => (
                                <li
                                    key={project.id}
                                    data-highlight-id={project.id}
                                    draggable={!searchTerm.trim()}
                                    onDragStart={(e) => handleDragStart(e, index)}
                                    onDragOver={(e) => handleDragOver(e, index)}
                                    onDragEnter={(e) => handleDragEnter(e, index)}
                                    onDrop={(e) => {
                                        e.stopPropagation();
                                        handleDrop(e, index);
                                    }}
                                    onDragEnd={handleDragEnd}
                                    className={`
                                        ${styles.draggable}
                                        ${draggedIndex === index ? styles.draggingItem : ''}
                                        ${dragOverIndex === index ? styles.dragOver : ''}
                                    `}
                                >
                                    <ProjectListItem
                                        project={project}
                                        isActive={project.id === currentProjectId}
                                        projectHrefBase={projectHrefBase}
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
