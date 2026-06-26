import React, { memo } from 'react';
import styles from './NavigationListEmpty.module.css';

export interface NavigationListEmptyProps {
  hasSearchTerm?: boolean;
  emptyLabel?: string;
  emptySearchLabel?: string;
  className?: string;
}

export const NavigationListEmpty: React.FC<NavigationListEmptyProps> = memo(({
  hasSearchTerm = false,
  emptyLabel = 'Список пуст.',
  emptySearchLabel = 'Ничего не найдено.',
  className,
}) => {
  return (
    <div className={`${styles.empty} ${className || ''}`}>
      <small>
        {hasSearchTerm ? emptySearchLabel : emptyLabel}
      </small>
    </div>
  );
});

NavigationListEmpty.displayName = 'NavigationListEmpty';

export default NavigationListEmpty;
