import { useId } from 'react';
import type { FC } from 'react';
import { FilterSidebarHeader, FilterSidebarList } from '../molecules';
import styles from '../styles/FilterSidebar.module.css';
import type { FilterSidebarProps } from '../types';

const DEFAULT_CREATE_ACTION_LABEL = 'Создать категорию';
const DEFAULT_EMPTY_TEXT = 'Нет элементов';

export const FilterSidebar: FC<FilterSidebarProps> = ({
    title,
    items,
    activeId = null,
    onSelect,
    headerAction,
    onCreate,
    createActionLabel = DEFAULT_CREATE_ACTION_LABEL,
    ariaLabel,
    emptyText = DEFAULT_EMPTY_TEXT,
    className = '',
}) => {
    const titleId = `filter-sidebar-title-${useId().replace(/:/g, '')}`;

    return (
        <aside
            className={`${styles.sidebar} ${className}`}
            aria-label={ariaLabel}
            aria-labelledby={ariaLabel ? undefined : titleId}
        >
            <FilterSidebarHeader
                title={title}
                titleId={titleId}
                headerAction={headerAction}
                onCreate={onCreate}
                createActionLabel={createActionLabel}
            />
            <div className={styles.content}>
                <FilterSidebarList
                    items={items}
                    activeId={activeId}
                    emptyText={emptyText}
                    onSelect={onSelect}
                />
            </div>
        </aside>
    );
};
