import type { ReactNode } from 'react';
import { Text } from '@fluentui/react-components';
import { AppHeader, useAppHeaderLayout } from '../containers/AppHeader';
import styles from './AppFluent.module.css';

export interface AppPageHeaderProps {
  title: string;
  description?: ReactNode;
  eyebrow?: string;
  actions?: ReactNode;
  children?: ReactNode;
  className?: string;
  compact?: boolean;
  sticky?: boolean;
}

export const AppPageHeader = ({
  title,
  description,
  eyebrow,
  actions,
  children,
  className = '',
  compact,
  sticky,
}: AppPageHeaderProps) => {
  const sectionLayout = useAppHeaderLayout();
  const resolvedCompact = compact ?? sectionLayout.compact ?? false;
  const resolvedSticky = sticky ?? sectionLayout.sticky ?? false;

  return (
    <AppHeader
      compact={resolvedCompact}
      sticky={resolvedSticky}
      className={`${styles.pageHeader} ${resolvedCompact ? styles.pageHeaderCompact : ''} ${className}`.trim()}
    >
      <div
        data-app-page-header-leading="true"
        className={`${styles.pageHeading} ${resolvedCompact ? styles.pageHeadingCompact : ''}`.trim()}
      >
        {eyebrow && (
          <Text
            data-app-page-header-meta="true"
            size={200}
            weight="semibold"
            className={styles.eyebrow}
          >
            {eyebrow}
          </Text>
        )}
        <Text
          data-app-page-header-title="true"
          as="h1"
          size={600}
          weight="semibold"
          className={styles.title}
        >
          {title}
        </Text>
        {description && (
          <div
            className={styles.description}
            title={typeof description === 'string' ? description : undefined}
          >
            <Text data-app-page-header-meta="true" size={300}>{description}</Text>
          </div>
        )}
        {children}
      </div>
      {actions && (
        <div
          data-app-page-header-actions="true"
          className={styles.pageActions}
        >
          {actions}
        </div>
      )}
    </AppHeader>
  );
};
