import React, { useRef, useState, FC, useEffect, memo, useMemo } from 'react';
import { createPortal } from 'react-dom';
import { TestCaseProject } from '../types';
import { Trash, Edit, Archive, ArchiveRestore, MoreVertical, Folder, FileText, CheckCircle, Clock } from 'lucide-react';
import { formatChatDateSmart } from '../../../utils/formatters';
import styles from './ProjectListItem.module.css';

// Компонент меню действий
const ActionMenu: FC<{
    isOpen: boolean;
    position: { top: number; left: number };
    onClose: () => void;
    onEdit: () => void;
    onArchive: () => void;
    onUnarchive: () => void;
    onDelete: () => void;
    isArchived: boolean;
}> = ({ isOpen, position, onClose, onEdit, onArchive, onUnarchive, onDelete, isArchived }) => {
    useEffect(() => {
        if (!isOpen) return;

        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as HTMLElement;
            if (!target.closest('.project-action-menu-root')) {
                onClose();
            }
        };

        document.addEventListener('mousedown', handleClickOutside);
        return () => document.removeEventListener('mousedown', handleClickOutside);
    }, [isOpen, onClose]);

    if (!isOpen) return null;

    return createPortal(
        <div
            className={`${styles.actionMenuDropdown} project-action-menu-root`}
            style={{ top: position.top, left: position.left }}
        >
            <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onEdit(); }}>
                <Edit size={14} />
                <span>Редактировать</span>
            </button>
            {isArchived ? (
                <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onUnarchive(); }}>
                    <ArchiveRestore size={14} />
                    <span>Вернуть из архива</span>
                </button>
            ) : (
                <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onArchive(); }}>
                    <Archive size={14} />
                    <span>Архивировать</span>
                </button>
            )}
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); }}>
                <Trash size={14} />
                <span>Удалить</span>
            </button>
        </div>,
        document.body
    );
};

interface ProjectListItemProps {
    project: TestCaseProject;
    isActive: boolean;
    onNavigate: (projectId: string) => void;
    onEdit: () => void;
    onArchive: () => void;
    onUnarchive: () => void;
    onDelete: () => void;
}

export const ProjectListItem: FC<ProjectListItemProps> = memo(({
    project,
    isActive,
    onNavigate,
    onEdit,
    onArchive,
    onUnarchive,
    onDelete,
}) => {
    const [isMenuOpen, setIsMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const moreButtonRef = useRef<HTMLButtonElement>(null);

    const isArchived = project.status === 'ARCHIVED';

    const handleContextMenu = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();
        const rect = { left: e.clientX, top: e.clientY };
        setMenuPosition({ top: rect.top, left: rect.left });
        setIsMenuOpen(true);
    };

    const handleMoreClick = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (moreButtonRef.current) {
            const rect = moreButtonRef.current.getBoundingClientRect();
            setMenuPosition({
                top: rect.bottom + 4,
                left: rect.right - 140
            });
        }
        setIsMenuOpen(true);
    };

    const handleEdit = () => {
        onEdit();
        setIsMenuOpen(false);
    };

    const handleArchive = () => {
        onArchive();
        setIsMenuOpen(false);
    };

    const handleUnarchive = () => {
        onUnarchive();
        setIsMenuOpen(false);
    };

    const handleDelete = () => {
        onDelete();
        setIsMenuOpen(false);
    };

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
            window.open(`/test-cases/projects/${project.id}`, '_blank');
            return;
        }
        onNavigate(project.id);
    };

    const handleAuxClick = (e: React.MouseEvent) => {
        if (e.button === 1) {
            e.preventDefault();
            window.open(`/test-cases/projects/${project.id}`, '_blank');
        }
    };

    return (
        <>
            <div
                onClick={handleClick}
                onAuxClick={handleAuxClick}
                onContextMenu={handleContextMenu}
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

                    <div className={styles.projectItemActions}>
                        <button
                            ref={moreButtonRef}
                            className={styles.moreButton}
                            onClick={handleMoreClick}
                            aria-label={`Действия для проекта ${project.name}`}
                        >
                            <MoreVertical size={16} />
                        </button>
                    </div>
                </div>

                {project.description && (
                    <div className={styles.projectDescription}>
                        {project.description}
                    </div>
                )}
            </div>

            <ActionMenu
                isOpen={isMenuOpen}
                position={menuPosition}
                onClose={() => setIsMenuOpen(false)}
                onEdit={handleEdit}
                onArchive={handleArchive}
                onUnarchive={handleUnarchive}
                onDelete={handleDelete}
                isArchived={isArchived}
            />
        </>
    );
});
