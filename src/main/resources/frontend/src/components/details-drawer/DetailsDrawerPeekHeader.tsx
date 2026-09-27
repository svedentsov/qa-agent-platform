import { Fragment, type ReactNode } from 'react';
import styles from './DetailsDrawer.module.css';

export type DetailsDrawerPeekHeaderMetadataItem = {
  id: string;
  label: ReactNode;
  value: ReactNode;
};

export type DetailsDrawerPeekHeaderMetadata = {
  ariaLabel: string;
  items: readonly DetailsDrawerPeekHeaderMetadataItem[];
};

export type DetailsDrawerPeekHeaderProps = {
  title: string;
  metadata?: DetailsDrawerPeekHeaderMetadata;
};

/** Shared title and definition-list metadata for peek-style details drawers. */
export const DetailsDrawerPeekHeader = ({
  title,
  metadata,
}: DetailsDrawerPeekHeaderProps) => (
  <div className={styles.peekHeader} data-details-drawer-peek-header="true">
    <div className={styles.peekHeaderTitle} title={title}>{title}</div>
    {metadata && metadata.items.length > 0 && (
      <dl
        className={styles.peekHeaderMetadata}
        aria-label={metadata.ariaLabel}
      >
        {metadata.items.map(item => (
          <Fragment key={item.id}>
            <dt>{item.label}</dt>
            <dd>{item.value}</dd>
          </Fragment>
        ))}
      </dl>
    )}
  </div>
);
