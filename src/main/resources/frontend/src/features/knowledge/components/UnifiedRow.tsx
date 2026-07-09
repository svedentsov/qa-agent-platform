import React, { FC, useState, useEffect, useRef, useCallback } from 'react';
import * as ReactDOM from 'react-dom';
import { Trash2, MoreVertical, Download, Loader2, Book, FileText, FolderPlus } from 'lucide-react';
import { UnifiedItem } from '../types';
import { StatusBadge } from './StatusBadge';
import { formatFileSize } from '../../../utils/formatters';
import { formatShortDate } from '../utils';
import { api } from '../../../api';
import { useCloseOnScroll } from '../../../hooks/useCloseOnScroll';
import toast from 'react-hot-toast';
import styles from './UnifiedRow.module.css';

interface UnifiedRowProps {
    item: UnifiedItem;
    isSelected: boolean;
    onSelect: (e: React.MouseEvent) => void;
    onClick: () => void;
    onDelete: () => void;
    onView?: () => void;
    onGenerateTests?: () => void;
    onLinkToProject?: (item: UnifiedItem) => void;
}

export const UnifiedRow: FC<UnifiedRowProps> = ({
    item,
    isSelected,
    onSelect,
    onClick,
    onDelete,
    onView,
    onGenerateTests,
    onLinkToProject
}) => {
    const [isMenuOpen, setIsMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const [isDropdownOpen, setIsDropdownOpen] = useState(false);
    const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
    const [isDownloading, setIsDownloading] = useState(false);

    const clickCountRef = useRef(0);
    const clickTimerRef = useRef<NodeJS.Timeout | null>(null);
    const dropdownButtonRef = useRef<HTMLButtonElement>(null);

    const closeMenus = useCallback(() => {
        setIsMenuOpen(false);
        setIsDropdownOpen(false);
    }, []);

    useCloseOnScroll(isMenuOpen || isDropdownOpen, closeMenus);

    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as HTMLElement;
            if (!target.closest('.action-menu-root')) setIsMenuOpen(false);
            if (!target.closest('.dropdown-menu-root')) setIsDropdownOpen(false);
        };
        if (isMenuOpen || isDropdownOpen) document.addEventListener('mousedown', handleClickOutside);
        return () => {
            document.removeEventListener('mousedown', handleClickOutside);
            if (clickTimerRef.current) clearTimeout(clickTimerRef.current);
        };
    }, [isMenuOpen, isDropdownOpen]);

    const handleContextMenu = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();
        clickCountRef.current += 1;
        if (clickCountRef.current === 1) {
            setMenuPosition({ top: e.clientY, left: e.clientX });
            setIsMenuOpen(true);
            clickTimerRef.current = setTimeout(() => { clickCountRef.current = 0; }, 500);
        } else if (clickCountRef.current >= 2) {
            if (clickTimerRef.current) { clearTimeout(clickTimerRef.current); clickTimerRef.current = null; }
            clickCountRef.current = 0;
            setIsMenuOpen(false);
        }
    };

    const handleDropdownToggle = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (!isDropdownOpen && dropdownButtonRef.current) {
            const rect = dropdownButtonRef.current.getBoundingClientRect();
            setDropdownPosition({ top: rect.bottom + 4, left: rect.right - 140 });
        }
        setIsDropdownOpen(!isDropdownOpen);
    };

    const handleDownload = async (e: React.MouseEvent) => {
        e.stopPropagation();
        if (isDownloading) return;

        let content = item.content;
        const fileName = item.type === 'file'
            ? item.title
            : `${item.title.replace(/[<>"/\\|?*]/g, '_')}.txt`;

        try {
            setIsDownloading(true);
            if (item.type === 'file' && !content) {
                toast.loading('Загрузка файла...', { id: 'download-file' });
                content = await api.getFileContent(item.id);
                toast.success('Файл загружен', { id: 'download-file' });
            }

            if (content) {
                const blob = new Blob([content], { type: 'text/plain' });
                const url = URL.createObjectURL(blob);
                const link = document.createElement('a');
                link.href = url;
                link.download = fileName;
                document.body.appendChild(link);
                link.click();
                document.body.removeChild(link);
                URL.revokeObjectURL(url);
            } else {
                toast.error('Пустой файл');
            }
        } catch (error) {
            toast.error('Ошибка скачивания файла');
            console.error(error);
        } finally {
            setIsDownloading(false);
        }
    };

    const handleLinkToProject = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (onLinkToProject) {
            onLinkToProject(item);
            setIsMenuOpen(false);
            setIsDropdownOpen(false);
        }
    };

    const contextMenu = isMenuOpen ? (
        <div className={`${styles.actionMenuDropdown} action-menu-root`} style={{ top: menuPosition.top, left: menuPosition.left }}>
            {item.type === 'page' && onGenerateTests && (
                <button className={`${styles.actionMenuItem} ${styles.actionMenuItemPrimary}`} onClick={(e) => { e.stopPropagation(); onGenerateTests(); setIsMenuOpen(false); }} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Импортировать в проект</span>
                </button>
            )}
            {item.type === 'file' && onLinkToProject && (
                <button className={styles.actionMenuItem} onClick={handleLinkToProject} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Привязать к проекту</span>
                </button>
            )}
            {item.type === 'file' && onGenerateTests && (
                <button className={`${styles.actionMenuItem} ${styles.actionMenuItemPrimary}`} onClick={(e) => { e.stopPropagation(); onGenerateTests(); setIsMenuOpen(false); }} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Импортировать в проект</span>
                </button>
            )}
            <button className={styles.actionMenuItem} onClick={(e) => { handleDownload(e); setIsMenuOpen(false); }} disabled={isDownloading} type="button" data-button-height="auto">
                {isDownloading ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />}
                <span>Скачать</span>
            </button>
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); setIsMenuOpen(false); }} type="button" data-button-height="auto">
                <Trash2 size={14} /><span>Удалить</span>
            </button>
        </div>
    ) : null;

    const dropdownMenu = isDropdownOpen ? (
        <div className={`${styles.actionMenuDropdown} dropdown-menu-root`} style={{ top: dropdownPosition.top, left: dropdownPosition.left }}>
            {item.type === 'page' && onGenerateTests && (
                <button className={`${styles.actionMenuItem} ${styles.actionMenuItemPrimary}`} onClick={(e) => { e.stopPropagation(); onGenerateTests(); setIsDropdownOpen(false); }} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Импортировать в проект</span>
                </button>
            )}
            {item.type === 'file' && onLinkToProject && (
                <button className={styles.actionMenuItem} onClick={handleLinkToProject} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Привязать к проекту</span>
                </button>
            )}
            {item.type === 'file' && onGenerateTests && (
                <button className={`${styles.actionMenuItem} ${styles.actionMenuItemPrimary}`} onClick={(e) => { e.stopPropagation(); onGenerateTests(); setIsDropdownOpen(false); }} type="button" data-button-height="auto">
                    <FolderPlus size={14} /><span>Импортировать в проект</span>
                </button>
            )}
            <button className={styles.actionMenuItem} onClick={(e) => { handleDownload(e); setIsDropdownOpen(false); }} disabled={isDownloading} type="button" data-button-height="auto">
                {isDownloading ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />}
                <span>Скачать</span>
            </button>
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); setIsDropdownOpen(false); }} type="button" data-button-height="auto">
                <Trash2 size={14} /><span>Удалить</span>
            </button>
        </div>
    ) : null;

    const preview = item.type === 'page'
        ? (item.content?.substring(0, 100) || '')
        : (item.mimeType || 'Файл');

    const displayDate = item.updatedAt || item.createdAt;

    return (
        <>
            <div role="row" className={`${styles.row} ${isSelected ? styles.rowSelected : ''}`} onClick={onClick} onContextMenu={handleContextMenu}>
                <div role="gridcell" className={styles.cellCheckbox} onClick={onSelect}>
                    <input type="checkbox" className={styles.checkbox} checked={isSelected} onChange={() => {}} />
                </div>
                <div role="gridcell" className={styles.titleCell}>
                    <div className={styles.iconWrapper}>
                        {item.type === 'page' ? <Book size={16} /> : <FileText size={16} />}
                    </div>
                    <span className={styles.mainTitle}>{item.title}</span>
                </div>
                <div role="gridcell" className={styles.previewCell}>{preview}</div>
                <div role="gridcell" className={styles.sizeCell}>{formatFileSize(item.size)}</div>
                <div role="gridcell" className={styles.metaCell}>{formatShortDate(displayDate)}</div>
                <div role="gridcell"><StatusBadge status={item.status} error={item.errorMessage} /></div>
                <div role="gridcell" className={styles.actionsCell} onClick={(e) => e.stopPropagation()}>
                    <button ref={dropdownButtonRef} className={styles.actionMenuBtn} onClick={handleDropdownToggle} title="Действия">
                        <MoreVertical size={16} />
                    </button>
                </div>
            </div>
            {contextMenu && ReactDOM.createPortal(contextMenu, document.body)}
            {dropdownMenu && ReactDOM.createPortal(dropdownMenu, document.body)}
        </>
    );
};
