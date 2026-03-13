import React, { useState, useCallback, memo, useMemo } from 'react';
import { TestCaseProject } from '../types';
import { Trash, Edit, Archive, ArchiveRestore, Folder, FileText, CheckCircle, Clock } from 'lucide-react';
import { formatChatDateSmart } from '../../../utils/formatters';
import { ContextMenu } from '../../../components/menu';
import type { ContextMenuItem, DropdownItem } from '../../../components/menu';
import { ItemActions } from '../../../components/shared/molecules';
import styles from './ProjectListItem.module.css';

interface ProjectListItemProps {
    project: TestCaseProject;
    isActive: boolean;
    onNavigate: (projectId: string) => void;
    onEdit: () => void;
    onArchive: () => void;
    onUnarchive: () => void;
    onDelete: () => void;
}

/**
 * Хук для отслеживания наведения на элемент
 */
const useHover = () => {
    const [isHovered, setIsHovered] = useState(false);
    
    const onMouseEnter = useCallback(() => setIsHovered(true), []);
    const onMouseLeave = useCallback(() => setIsHovered(false), []);
    
    return { isHovered, onMouseEnter, onMouseLeave };
};

export const ProjectListItem: React.FC<ProjectListItemProps> = memo(({
    project,
    isActive,
    onNavigate,
    onEdit,
    onArchive,
    onUnarchive,
    onDelete,
}) => {
    const isArchived = project.status === 'ARCHIVED';
    const { isHovered, onMouseEnter, onMouseLeave } = useHover();

    const handleEdit = useCallback(() => onEdit(), [onEdit]);
    const handleArchive = useCallback(() => onArchive(), [onArchive]);
    const handleUnarchive = useCallback(() => onUnarchive(), [onUnarchive]);
    const handleDelete = useCallback(() => onDelete(), [onDelete]);

    // Пункты меню (общие для контекстного и dropdown меню)
    const menuItems: (ContextMenuItem | DropdownItem)[] = useMemo(() => [
        {
            key: 'edit',
            label: 'Редактировать',
            icon: <Edit size={14} />,
            onClick: handleEdit,
        },
        isArchived
            ? {
                key: 'unarchive',
                label: 'Вернуть из архива',
                icon: <ArchiveRestore size={14} />,
                onClick: handleUnarchive,
            }
            : {
                key: 'archive',
                label: 'Архивировать',
                icon: <Archive size={14} />,
                onClick: handleArchive,
            },
        {
            key: 'delete',
            label: 'Удалить',
            icon: <Trash size={14} />,
            onClick: handleDelete,
            variant: 'danger' as const,
        },
    ], [handleEdit, handleArchive, handleUnarchive, handleDelete, isArchived]);

    const formattedDate = useMemo(() =>
        formatChatDateSmart(project.updatedAt),
        [project.updatedAt]
    );

    const itemClasses = [
        styles.projectItem,
        isActive ? styles.active : '',
        isArchived ? styles.archived : ''
    ].filter(Boolean).join(' ');

    const handleClick = (e: React.MouseEvent) => {
        if (e.ctrlKey || e.metaKey || e.button === 1) {
            e.preventDefault();
            window.open(`/tms/projects/${project.id}`, '_blank');
            return;
        }
        onNavigate(project.id);
    };

    const handleAuxClick = (e: React.MouseEvent) => {
        if (e.button === 1) {
            e.preventDefault();
            window.open(`/tms/projects/${project.id}`, '_blank');
        }
    };

    return (
        <ContextMenu items={menuItems}>
            <div
                onClick={handleClick}
                onAuxClick={handleAuxClick}
                onMouseEnter={onMouseEnter}
                onMouseLeave={onMouseLeave}
                className={itemClasses}
                role="button"
                tabIndex={0}
                aria-current={isActive ? 'page' : undefined}
            >
                <div className={styles.projectItemHeader}>
                    <div className={styles.projectTitleWrapper}>
                        <Folder size={16} className={styles.projectIcon} />
                        <span className={styles.projectTitle} title={project.name}>
                            {project.name}
                        </span>
                        {isArchived && (
                            <Archive size={14} className={styles.archiveIcon} title="В архиве" />
                        )}
                    </div>
                    <span className={styles.projectDate}>{formattedDate}</span>
                </div>

                <div className={styles.projectItemBody}>
                    <div className={styles.projectMetrics}>
                        <span className={styles.metric} title="Всего тест-кейсов">
                            <FileText size={12} />
                            {project.totalTestCases}
                        </span>
                        <span className={styles.metric} title="Активные">
                            <CheckCircle size={12} />
                            {project.activeTestCases}
                        </span>
                        <span className={styles.metric} title="Черновики">
                            <Clock size={12} />
                            {project.draftTestCases}
                        </span>
                    </div>

                    <ItemActions
                        items={menuItems}
                        isHovered={isHovered}
                    />
                </div>

                {project.description && (
                    <div className={styles.projectDescription}>
                        {project.description}
                    </div>
                )}
            </div>
        </ContextMenu>
    );
});