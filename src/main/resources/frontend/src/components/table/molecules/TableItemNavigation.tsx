import { ArrowDown, ArrowUp } from 'lucide-react';
import React from 'react';
import { Button } from '../../elements';
import styles from './TableItemNavigation.module.css';

export type TableItemNavigationAction = {
  disabled?: boolean;
  onClick: () => void;
  ariaLabel?: string;
  title?: string;
};

export interface TableItemNavigationProps {
  previous?: TableItemNavigationAction;
  next?: TableItemNavigationAction;
  className?: string;
}

const defaultLabels = {
  previous: 'Предыдущая проверка (K)',
  next: 'Следующая проверка (J)',
} as const;

/**
 * Shared table-item navigation for peek/detail surfaces.
 *
 * The action contract deliberately stays data-oriented: the owner supplies
 * the already sorted/filtered neighbours, while this molecule owns the
 * consistent icon-only button treatment and accessible labels.
 */
export const TableItemNavigation: React.FC<TableItemNavigationProps> = ({
  previous,
  next,
  className = '',
}) => {
  if (!previous && !next) return null;

  const rootClassName = [styles.root, className].filter(Boolean).join(' ');
  const previousLabel = previous?.ariaLabel ?? defaultLabels.previous;
  const nextLabel = next?.ariaLabel ?? defaultLabels.next;

  return (
    <div
      className={rootClassName}
      role="group"
      aria-label="Навигация по элементам таблицы"
      data-table-item-navigation="true"
    >
      {previous && (
        <Button
          type="button"
          appearance="subtle"
          icon={<ArrowUp aria-hidden="true" />}
          iconOnly
          aria-label={previousLabel}
          title={previous.title ?? previousLabel}
          disabled={previous.disabled}
          className={styles.button}
          data-table-item-navigation-direction="previous"
          onClick={previous.onClick}
        />
      )}
      {next && (
        <Button
          type="button"
          appearance="subtle"
          icon={<ArrowDown aria-hidden="true" />}
          iconOnly
          aria-label={nextLabel}
          title={next.title ?? nextLabel}
          disabled={next.disabled}
          className={styles.button}
          data-table-item-navigation-direction="next"
          onClick={next.onClick}
        />
      )}
    </div>
  );
};

TableItemNavigation.displayName = 'TableItemNavigation';
