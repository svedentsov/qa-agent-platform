import type { ReactNode } from 'react';
import { SidebarLayoutShell } from '../../../components';
import styles from './TestCaseUnifiedPage.module.css';

interface TestCasePageShellProps {
  header: ReactNode;
  sidebar: ReactNode;
  children: ReactNode;
}

/**
 * Keeps the test-case editor header above both the project list and editor.
 */
export const TestCasePageShell = ({
  header,
  sidebar,
  children,
}: TestCasePageShellProps) => (
  <SidebarLayoutShell
    header={header}
    sidebar={sidebar}
    persistenceKey="tms-project-list"
    workspaceClassName={styles.layout}
    contentClassName={styles.content}
  >
    {children}
  </SidebarLayoutShell>
);
