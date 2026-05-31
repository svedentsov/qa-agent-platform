import type { FC } from 'react';
import { TableOfContentsItem } from '../atoms';
import styles from '../styles/TableOfContents.module.css';
import type {
  TableOfContentsItem as TableOfContentsItemModel,
  TableOfContentsItemSelectHandler,
} from '../types';

export interface TableOfContentsListProps {
  items: TableOfContentsItemModel[];
  activeItemId?: string | null;
  onItemSelect?: TableOfContentsItemSelectHandler;
  registerItemRef?: (itemId: string, element: HTMLAnchorElement | null) => void;
}

export const TableOfContentsList: FC<TableOfContentsListProps> = ({
  items,
  activeItemId,
  onItemSelect,
  registerItemRef,
}) => (
  <ol className={styles.list}>
    {items.map((item) => (
      <TableOfContentsItem
        key={item.id}
        item={item}
        active={item.id === activeItemId}
        onSelect={onItemSelect}
        itemRef={(element) => registerItemRef?.(item.id, element)}
      />
    ))}
  </ol>
);
