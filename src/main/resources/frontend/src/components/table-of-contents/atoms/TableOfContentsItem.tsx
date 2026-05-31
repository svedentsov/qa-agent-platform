import React, { FC } from 'react';
import styles from '../styles/TableOfContents.module.css';
import type { TableOfContentsItem as TableOfContentsItemModel, TableOfContentsItemSelectHandler } from '../types';

export interface TableOfContentsItemProps {
  item: TableOfContentsItemModel;
  active?: boolean;
  onSelect?: TableOfContentsItemSelectHandler;
  itemRef?: (element: HTMLAnchorElement | null) => void;
}

const clampLevel = (level: number | undefined): number => {
  if (!level || Number.isNaN(level)) {
    return 2;
  }

  return Math.min(Math.max(level, 1), 6);
};

export const TableOfContentsItem: FC<TableOfContentsItemProps> = ({
  item,
  active = false,
  onSelect,
  itemRef,
}) => {
  const levelClassName = styles[`level${clampLevel(item.level)}`] ?? '';

  return (
    <li className={`${styles.item} ${levelClassName}`}>
      <a
        ref={itemRef}
        href={item.href ?? `#${item.id}`}
        className={`${styles.link} ${active ? styles.linkActive : ''}`}
        aria-current={active ? 'location' : undefined}
        onClick={(event) => onSelect?.(event, item)}
      >
        {item.title}
      </a>
    </li>
  );
};
