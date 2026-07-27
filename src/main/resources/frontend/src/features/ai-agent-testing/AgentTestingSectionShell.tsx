import type { ReactNode } from 'react';
import { AppHeaderLayoutProvider } from '../../components/containers/AppHeader';
import searchIconPolicyStyles from '../../components/fluent/SectionSearchIconPolicy.module.css';
import styles from './AgentTestingSectionShell.module.css';

const contextualAgentTestingPaths = [
  '/agentops/run-inspector',
  '/agentops/evidence-trace',
  '/agentops/run-lineage',
] as const;

export const isAgentTestingSectionPath = (pathname: string): boolean => (
  pathname.startsWith('/ai-agent-testing')
  || pathname === '/agent-runtime/task-workspaces'
  || pathname === '/agentops/support-quality'
  || contextualAgentTestingPaths.some((path) => pathname === path || pathname.startsWith(`${path}/`))
  || (
    pathname.startsWith('/agentops/runs/')
    && (
      pathname.endsWith('/review')
      || pathname.endsWith('/monitoring')
      || pathname.endsWith('/failure-diagnostics')
    )
  )
);

export const AgentTestingSectionShell = ({ children }: { children: ReactNode }) => (
  <AppHeaderLayoutProvider compact sticky>
    <div
      className={`${styles.shell} ${searchIconPolicyStyles.withoutDecorativeSearchIcons}`}
      data-agent-testing-section="true"
    >
      {children}
    </div>
  </AppHeaderLayoutProvider>
);
