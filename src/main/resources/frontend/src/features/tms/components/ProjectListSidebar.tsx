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

    // Fetch projects - MUST be called before any code that uses 'projects'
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
            navigate(`/tms/projects/${newProject.id}`);
        },
        onError: (error: Error) => {
            toast.error(`Ошибка создания проекта: ${error.message}`);
        },
    });

    // Handler for quick project creation
    const handleCreateProject = useCallback(() => {
        createProjectMutation.mutate();
    }, [createProjectMutation]);

    // Drag and drop state
    const [draggedIndex, setDraggedIndex] = useState<number | null>(null);
    const [dragOverIndex, setDragOverIndex] = useState<number | null>(null);
    const [isDragging, setIsDragging] = useState(false);

    // Reorder projects state - используем projects напрямую как начальное значение
    const [orderedProjects, setOrderedProjects] = useState<TestCaseProject[]>(() => [...projects]);

    // Ref для хранения предыдущих данных проектов (для сравнения)
    const prevProjectsDataRef = useRef<string>('');

    // Sync ordered projects with fetched projects когда projects изменился
    React.useEffect(() => {
        // Создаём уникальный ключ на основе ID и счётчиков тест-кейсов для обнаружения изменений
        const projectsDataKey = projects
            .map(p => `${p.id}:${p.totalTestCases}:${p.activeTestCases}:${p.draftTestCases}:${p.updatedAt}`)
            .sort()
            .join('|');

        // Обновляем если:
        // 1. Изменилось количество проектов
        // 2. Изменились данные проектов (счётчики, updatedAt)
        // 3. orderedProjects пуст, но projects есть
        if (projectsDataKey !== prevProjectsDataRef.current ||
            (projects.length > 0 && orderedProjects.length === 0)) {
            prevProjectsDataRef.current = projectsDataKey;

            // Если у пользователя есть свой порядок (orderedProjects не пуст),
            // сохраняем порядок, но обновляем данные проектов
            if (orderedProjects.length > 0 && projects.length === orderedProjects.length) {
                // Создаём Map для быстрого поиска обновлённых данных
                const projectsMap = new Map(projects.map(p => [p.id, p]));
                // Обновляем данные в существующем порядке
                const updatedOrdered = orderedProjects.map(op => {
                    const updated = projectsMap.get(op.id);
                    return updated || op;
                });
                setOrderedProjects(updatedOrdered);
            } else {
                // Если порядка нет или количество изменилось - берём новый список
                setOrderedProjects([...projects]);
            }
        }
    }, [projects]);

    // Use ordered projects for display, fallback to filteredProjects
    const displayProjects = useMemo(() => {
        const source = orderedProjects.length > 0 ? orderedProjects : projects;
        if (searchTerm.trim()) {
            return source.filter(
                (p: TestCaseProject) =>
                    p.name.toLowerCase().includes(searchTerm.toLowerCase()) ||
                    (p.description && p.description.toLowerCase().includes(searchTerm.toLowerCase()))
            );
        }
        return source;
    }, [orderedProjects, projects, searchTerm]);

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

    // Track last reorder request to prevent duplicates
    const lastReorderRef = useRef<string>('');
    
    // Reorder projects mutation
    const reorderMutation = useMutation({
        mutationFn: async (projectIds: string[]) => {
            // Prevent duplicate requests
            const requestKey = projectIds.join(',');
            if (lastReorderRef.current === requestKey) {
                return;
            }
            lastReorderRef.current = requestKey;
            
            await api.reorderProjects(projectIds);
        },
        onSuccess: () => {
            lastReorderRef.current = '';
            toast.success('Порядок проектов сохранён');
            queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
        },
        onError: (error: any) => {
            lastReorderRef.current = '';
            const message = error?.responseBody?.message || error?.message || 'Неизвестная ошибка';
            toast.error(`Ошибка сохранения порядка: ${message}`);
        },
    });

    // Drag handlers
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
        // Only clear if leaving the list entirely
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

        // Reorder projects
        const newOrdered = [...orderedProjects];
        const [draggedItem] = newOrdered.splice(draggedIndex, 1);
        newOrdered.splice(dropIndex, 0, draggedItem);
        
        setOrderedProjects(newOrdered);

        setDraggedIndex(null);
        setDragOverIndex(null);
        setIsDragging(false);
        
        // Сохраняем порядок проектов на сервере
        const projectIds = newOrdered.map(p => p.id);
        reorderMutation.mutate(projectIds);
    }, [draggedIndex, orderedProjects, reorderMutation]);

    const handleDragEnd = useCallback(() => {
        setDraggedIndex(null);
        setDragOverIndex(null);
        setIsDragging(false);
    }, []);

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
