import React, { FC, useState, useMemo } from 'react';
import { Modal } from '../../../components/Modal';
import { Search, Trello, Github, MessageSquare, Server, Plug, Share2, Box, Code2, X } from 'lucide-react';
import styles from './IntegrationTypeModal.module.css';

interface IntegrationTypeOption {
    id: string;
    name: string;
    description: string;
    category: string;
    icon: React.ElementType;
}

const INTEGRATION_TYPES: IntegrationTypeOption[] = [
    { id: 'JIRA', name: 'Jira Software', category: 'Project Management', description: 'Синхронизация задач и баг-репортов.', icon: Trello },
    { id: 'GITHUB', name: 'GitHub', category: 'Developer Tools', description: 'Анализ кода, PR вебхуки и управление версиями.', icon: Github },
    { id: 'CONFLUENCE', name: 'Confluence', category: 'Knowledge Base', description: 'Индексация документации для базы знаний RAG.', icon: MessageSquare },
    { id: 'JENKINS', name: 'Jenkins', category: 'CI/CD', description: 'Управление пайплайнами сборки и деплоя.', icon: Server },
    { id: 'ACCESSIBILITY', name: 'Accessibility Scanner', category: 'Developer Tools', description: 'Инструмент для автоматического аудита доступности.', icon: Plug },
    { id: 'NEO4J', name: 'Neo4j', category: 'Database', description: 'Графовая база данных для хранения сложных связей кода.', icon: Share2 },
    { id: 'CUSTOM', name: 'Custom Webhook', category: 'Developer Tools', description: 'Универсальная интеграция через входящие/исходящие вебхуки.', icon: Box },
    { id: 'SONARQUBE', name: 'SonarQube', category: 'Developer Tools', description: 'Импорт метрик качества кода и технического долга.', icon: Code2 },
];

const CATEGORIES = ['All', 'Project Management', 'Developer Tools', 'Knowledge Base', 'CI/CD', 'Database'];

interface IntegrationTypeModalProps {
    isOpen: boolean;
    onClose: () => void;
    onSelect: (typeId: string) => void;
}

export const IntegrationTypeModal: FC<IntegrationTypeModalProps> = ({ isOpen, onClose, onSelect }) => {
    const [selectedCategory, setSelectedCategory] = useState('All');
    const [searchTerm, setSearchTerm] = useState('');

    const filteredItems = useMemo(() => {
        return INTEGRATION_TYPES.filter(item => {
            const matchesCategory = selectedCategory === 'All' || item.category === selectedCategory;
            const matchesSearch = item.name.toLowerCase().includes(searchTerm.toLowerCase()) ||
                                  item.description.toLowerCase().includes(searchTerm.toLowerCase());
            return matchesCategory && matchesSearch;
        });
    }, [selectedCategory, searchTerm]);

    return (
        <Modal
            isOpen={isOpen}
            onClose={onClose}
            title="Добавить интеграцию"
            maxWidth="1100px"
            noPadding={true}
        >
            <div className={styles.modalBody}>
                {/* Левая панель: Категории */}
                <div className={`${styles.sidebar} customScrollbar`}>
                    {CATEGORIES.map(cat => (
                        <button
                            key={cat}
                            className={`${styles.categoryButton} ${selectedCategory === cat ? styles.active : ''}`}
                            onClick={() => setSelectedCategory(cat)}
                        >
                            {cat}
                        </button>
                    ))}
                </div>

                {/* Правая панель: Контент */}
                <div className={styles.content}>
                    {/* Хедер с заголовком и поиском */}
                    <div className={styles.headerRow}>
                        <h4 className={styles.sectionTitle}>
                            {selectedCategory === 'All' ? 'Все интеграции' : selectedCategory}
                        </h4>

                        <div className={styles.searchWrapper}>
                            <Search className={styles.searchIcon} size={16} />
                            <input
                                type="text"
                                className={styles.searchInput}
                                placeholder="Поиск интеграций..."
                                value={searchTerm}
                                onChange={(e) => setSearchTerm(e.target.value)}
                                autoFocus
                            />
                            {searchTerm && (
                                <button
                                    className={styles.clearButton}
                                    onClick={() => setSearchTerm('')}
                                    aria-label="Очистить поиск"
                                >
                                    <X size={14} />
                                </button>
                            )}
                        </div>
                    </div>

                    {/* Сетка карточек */}
                    <div className={`${styles.gridWrapper} customScrollbar`}>
                        <div className={styles.grid}>
                            {filteredItems.map(item => (
                                <div
                                    key={item.id}
                                    className={styles.card}
                                    onClick={() => onSelect(item.id)}
                                    role="button"
                                    tabIndex={0}
                                    onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && onSelect(item.id)}
                                >
                                    <div className={styles.cardHeader}>
                                        <div className={styles.iconBox}>
                                            <item.icon size={20} strokeWidth={2} />
                                        </div>
                                        <span className={styles.cardTitle}>{item.name}</span>
                                    </div>
                                    <p className={styles.cardDesc}>{item.description}</p>
                                </div>
                            ))}
                        </div>

                        {filteredItems.length === 0 && (
                            <div className={styles.emptyState}>
                                Интеграции не найдены
                            </div>
                        )}
                    </div>
                </div>
            </div>
        </Modal>
    );
};
