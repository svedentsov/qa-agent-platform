import type { FC, ReactNode } from 'react';
import { FilterSidebarCreateButton, FilterSidebarTitle } from '../atoms';
import styles from '../styles/FilterSidebar.module.css';

export interface FilterSidebarHeaderProps {
    title: ReactNode;
    titleId: string;
    headerAction?: ReactNode;
    onCreate?: () => void;
    createActionLabel: string;
}

export const FilterSidebarHeader: FC<FilterSidebarHeaderProps> = ({
    title,
    titleId,
    headerAction,
    onCreate,
    createActionLabel,
}) => {
    const action = headerAction ?? (onCreate ? (
        <FilterSidebarCreateButton label={createActionLabel} onClick={onCreate} />
    ) : null);

    return (
        <div className={styles.top}>
            <FilterSidebarTitle id={titleId}>{title}</FilterSidebarTitle>
            {action && (
                <div className={styles.headerAction}>
                    {action}
                </div>
            )}
        </div>
    );
};
