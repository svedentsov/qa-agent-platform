import React, { FC, useState, useRef, useEffect } from 'react';
import * as ReactDOM from 'react-dom';
import { Plus, FileText, Upload } from 'lucide-react';
import { SearchInput } from '../../../components/SearchInput';
import { useKnowledgeStore } from '../useKnowledgeStore';
import { useFileManagerStore } from '../../file-manager/useFileManagerStore';
import styles from './KnowledgePageToolbar.module.css';

interface KnowledgePageToolbarProps {
    onCreatePage?: () => void;
    onUploadFile?: () => void;
}

export const KnowledgePageToolbar: FC<KnowledgePageToolbarProps> = ({ onCreatePage, onUploadFile }) => {
    const { searchTerm, setSearchTerm } = useKnowledgeStore();
    const { setSearchTerm: setFileSearchTerm } = useFileManagerStore();
    const [isMenuOpen, setIsMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const buttonRef = useRef<HTMLButtonElement>(null);
    const timeoutRef = useRef<NodeJS.Timeout | null>(null);

    // Единый поиск для страниц и файлов
    const handleSearchChange = (value: string) => {
        setSearchTerm(value);
        setFileSearchTerm(value);
    };

    const updateMenuPosition = () => {
        if (buttonRef.current) {
            const rect = buttonRef.current.getBoundingClientRect();
            setMenuPosition({
                top: rect.bottom + 4,
                left: rect.right - 180 // Выравнивание по правому краю кнопки
            });
        }
    };

    const handleMouseEnter = () => {
        if (timeoutRef.current) {
            clearTimeout(timeoutRef.current);
            timeoutRef.current = null;
        }
        updateMenuPosition();
        setIsMenuOpen(true);
    };

    const handleMouseLeave = () => {
        timeoutRef.current = setTimeout(() => {
            setIsMenuOpen(false);
        }, 150);
    };

    useEffect(() => {
        return () => {
            if (timeoutRef.current) {
                clearTimeout(timeoutRef.current);
            }
        };
    }, []);

    const dropdownMenu = isMenuOpen ? (
        <div 
            className={styles.dropdownMenu}
            style={{
                position: 'fixed',
                top: menuPosition.top,
                left: menuPosition.left,
                zIndex: 9999
            }}
            onMouseEnter={handleMouseEnter}
            onMouseLeave={handleMouseLeave}
        >
            {onCreatePage && (
                <button 
                    className={styles.dropdownItem} 
                    onClick={onCreatePage}
                >
                    <FileText size={16} />
                    <span>Текстовый документ</span>
                </button>
            )}
            {onUploadFile && (
                <button 
                    className={styles.dropdownItem} 
                    onClick={onUploadFile}
                >
                    <Upload size={16} />
                    <span>Загрузить файлы</span>
                </button>
            )}
        </div>
    ) : null;

    return (
        <div className={styles.toolbar} role="toolbar">
            <h1 className={styles.pageTitle}>База знаний</h1>

            <div className={styles.rightActions}>
                <div className={styles.searchWrapper}>
                    <SearchInput
                        value={searchTerm}
                        onChange={handleSearchChange}
                        placeholder="Поиск по базе знаний..."
                        isAlwaysHighlighted={!!searchTerm}
                    />
                </div>
                {(onCreatePage || onUploadFile) && (
                    <div className={styles.createBtnWrapper}>
                        <button
                            ref={buttonRef}
                            className={styles.createBtn}
                            aria-label="Создать"
                            onMouseEnter={handleMouseEnter}
                            onMouseLeave={handleMouseLeave}
                        >
                            <Plus size={18} />
                            <span>Создать</span>
                        </button>
                    </div>
                )}
            </div>
            {dropdownMenu && ReactDOM.createPortal(dropdownMenu, document.body)}
        </div>
    );
};
