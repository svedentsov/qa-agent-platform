import React, { memo, useMemo } from 'react';
import type { ReactNode } from 'react';
import { formatChatDateSmart } from '../../../utils/formatters';
import styles from './NavigationItemHeader.module.css';

export interface NavigationItemHeaderProps {
  title: string;
  timestamp?: string;
  density?: 'default' | 'compact';
  titleTypography?: 'default' | 'compact';
  leadingControl?: ReactNode;
  leadingIcon?: ReactNode;
  badge?: ReactNode;
  trailing?: ReactNode;
}

export const NavigationItemHeader: React.FC<NavigationItemHeaderProps> = memo(({
  title,
  timestamp,
  density = 'default',
  titleTypography,
  leadingControl,
  leadingIcon,
  badge,
  trailing,
}) => {
  const formattedDate = useMemo(() =>
    timestamp ? formatChatDateSmart(timestamp) : '',
    [timestamp]
  );
  const trailingContent = trailing ?? formattedDate;
  const effectiveTitleTypography = titleTypography ?? (density === 'compact' ? 'compact' : 'default');
  const titleClassName = [
    styles.title,
    effectiveTitleTypography === 'compact' ? styles.titleCompact : '',
  ].filter(Boolean).join(' ');

  return (
    <div className={`${styles.header} ${density === 'compact' ? styles.compact : ''}`}>
      <span className={styles.titleWrapper}>
        {leadingControl && (
          <span className={styles.leadingControl}>
            {leadingControl}
          </span>
        )}
        {leadingIcon && (
          <span className={styles.leadingIcon} aria-hidden="true">
            {leadingIcon}
          </span>
        )}
        <span className={titleClassName} title={title}>
          {title}
        </span>
        {badge && (
          <span className={styles.badge}>
            {badge}
          </span>
        )}
      </span>
      {trailingContent && (
        <span className={styles.date}>
          {trailingContent}
        </span>
      )}
    </div>
  );
});

NavigationItemHeader.displayName = 'NavigationItemHeader';

export default NavigationItemHeader;
