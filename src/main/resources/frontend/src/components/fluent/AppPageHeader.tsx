import type { ReactNode } from 'react';
import { Text } from '@fluentui/react-components';
import styles from './AppFluent.module.css';

interface AppPageHeaderProps {
  title: string;
  description?: ReactNode;
  eyebrow?: string;
  actions?: ReactNode;
  children?: ReactNode;
  className?: string;
}

export const AppPageHeader = ({
  title,
  description,
  eyebrow,
  actions,
  children,
  className = '',
}: AppPageHeaderProps) => (
  <header data-app-page-header="true" className={`${styles.pageHeader} ${className}`.trim()}>
    <div className={styles.pageHeading}>
      {eyebrow && <Text size={200} weight="semibold" className={styles.eyebrow}>{eyebrow}</Text>}
      <Text as="h1" size={600} weight="semibold" className={styles.title}>{title}</Text>
      {description && (
        <div
          className={styles.description}
          title={typeof description === 'string' ? description : undefined}
        >
          <Text size={300}>{description}</Text>
        </div>
      )}
      {children}
    </div>
    {actions && <div className={styles.pageActions}>{actions}</div>}
  </header>
);
