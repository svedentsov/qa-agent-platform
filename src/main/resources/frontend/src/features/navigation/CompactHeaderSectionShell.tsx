import type { ReactNode } from 'react';
import { AppHeaderLayoutProvider } from '../../components/containers/AppHeader';
import styles from './CompactHeaderSectionShell.module.css';

const compactHeaderSectionRoots = [
  '/users',
  '/access',
  '/data-tools',
  '/schedule',
] as const;

export const isCompactHeaderSectionPath = (pathname: string): boolean => (
  compactHeaderSectionRoots.some((root) => pathname === root || pathname.startsWith(`${root}/`))
);

export const CompactHeaderSectionShell = ({ children }: { children: ReactNode }) => (
  <AppHeaderLayoutProvider compact sticky>
    <div className={styles.shell} data-compact-header-section="true">
      {children}
    </div>
  </AppHeaderLayoutProvider>
);
