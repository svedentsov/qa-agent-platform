import React, { FC, useState, useMemo } from 'react';
import { Modal } from '../../../components/Modal';
import { Search, X } from 'lucide-react';
import { INTEGRATIONS_CONFIG, CATEGORIES } from '../IntegrationsConfig';
import styles from './IntegrationTypeModal.module.css';

interface IntegrationTypeModalProps {
    isOpen: boolean;
    onClose: () => void;
    onSelect: (typeId: string) => void;
}

export const IntegrationTypeModal: FC<IntegrationTypeModalProps> = ({ isOpen, onClose, onSelect }) => {
    const [selectedCategory, setSelectedCategory] = useState('All');
    const [searchTerm, setSearchTerm] = useState('');

    const filteredItems = useMemo(() => {
        return INTEGRATIONS_CONFIG.filter(item => {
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
                {/* Sidebar Categories */}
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

                {/* Main Content */}
                <div className={styles.content}>
                    <div className={styles.headerRow}>
                        <h4 className={styles.sectionTitle}>
                            {selectedCategory === 'All' ? 'Все интеграции' : selectedCategory}
                        </h4>

                        <div className={styles.searchWrapper}>
                            <Search className={styles.searchIcon} size={16} />
                            <input
                                type="text"
                                className={styles.searchInput}
                                placeholder="Поиск..."
                                value={searchTerm}
                                onChange={(e) => setSearchTerm(e.target.value)}
                                autoFocus
                            />
                            {searchTerm && (
                                <button className={styles.clearButton} onClick={() => setSearchTerm('')}>
                                    <X size={14} />
                                </button>
                            )}
                        </div>
                    </div>

                    <div className={`${styles.gridWrapper} customScrollbar`}>
                        <div className={styles.grid}>
                            {filteredItems.map(item => (
                                <div
                                    key={item.id}
                                    className={styles.card}
                                    onClick={() => onSelect(item.id)} // <--- Передаем выбор наверх
                                    role="button"
                                    tabIndex={0}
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
                    </div>
                </div>
            </div>
        </Modal>
    );
};
