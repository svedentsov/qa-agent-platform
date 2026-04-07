/**
 * Сайдбар категорий промптов
 */

import React from 'react';
import { Plus, FolderOpen, Hash } from 'lucide-react';
import { usePromptStore } from '../store/usePromptStore';
import styles from './CategorySidebar.module.css';

export const CategorySidebar: React.FC = () => {
    const { categories, filters, setFilter } = usePromptStore();
    
    // Безопасное извлечение с дефолтными значениями
    const safeCategories = categories ?? [];
    const safeFilters = filters ?? {};

    const handleCategoryClick = (categoryId: string | null) => {
        setFilter({ categoryId });
    };

    return (
        <aside className={styles.sidebar}>
            <div className={styles.header}>
                <h3 className={styles.title}>Категории</h3>
            </div>
            
            <ul className={styles.list}>
            <li 
                    className={`${styles.item} ${!safeFilters.categoryId ? styles.active : ''}`}
                    onClick={() => handleCategoryClick(null)}
                >
                    <FolderOpen size={16} className={styles.icon} />
                    <span>Все промпты</span>
                </li>
                
                {safeCategories.map((category) => (
                    <li
                        key={category.id}
                        className={`${styles.item} ${safeFilters.categoryId === category.id ? styles.active : ''}`}
                        onClick={() => handleCategoryClick(category.id)}
                    >
                        {category.icon ? (
                            <span className={styles.icon}>{category.icon}</span>
                        ) : (
                            <Hash size={16} className={styles.icon} />
                        )}
                        <span>{category.name}</span>
                        {category.color && (
                            <span 
                                className={styles.colorDot}
                                style={{ backgroundColor: category.color }}
                            />
                        )}
                    </li>
                ))}
            </ul>
        </aside>
    );
};