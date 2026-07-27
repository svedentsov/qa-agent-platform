import type { ReactNode } from 'react';
import { AppHeaderLayoutProvider } from '../../components/containers/AppHeader';
import searchIconPolicyStyles from '../../components/fluent/SectionSearchIconPolicy.module.css';
import styles from './AgentsSectionShell.module.css';

const agentSectionRoots = [
  '/agents',
  '/skills',
  '/agent-skill-curator',
  '/agent-doctor-health',
  '/agent-experience-memory',
  '/agent-learning',
] as const;

export const isAgentsSectionPath = (pathname: string): boolean => (
  agentSectionRoots.some((root) => pathname === root || pathname.startsWith(`${root}/`))
);

export const AgentsSectionShell = ({ children }: { children: ReactNode }) => (
  <AppHeaderLayoutProvider compact sticky>
    <div
      className={`${styles.shell} ${searchIconPolicyStyles.withoutDecorativeSearchIcons}`}
      data-agents-section="true"
    >
      {children}
    </div>
  </AppHeaderLayoutProvider>
);
