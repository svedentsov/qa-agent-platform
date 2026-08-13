import { isMetricsSectionPath } from '../../features/agentops/navigation/MetricsSectionShell';

const fluentMigrationPrefixes = [
  '/schedule',
  '/design-system',
  '/agents',
  '/agent-skill-curator',
  '/agent-doctor-health',
  '/agent-experience-memory',
  '/agent-learning',
  '/ai-agent-testing',
  '/agent-runtime/task-workspaces',
  '/agentops/support-quality',
  '/agentops/run-inspector',
  '/agentops/evidence-trace',
  '/agentops/run-lineage',
  '/users',
  '/access',
  '/audit',
] as const;

const legacyPagePaths = ['/agents'] as const;
const legacyPagePrefixes = ['/skills'] as const;

export const isFluentMigrationPath = (pathname: string): boolean => {
  if (
    legacyPagePaths.some((path) => pathname === path)
    || legacyPagePrefixes.some((prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`))
  ) {
    return false;
  }

  return (
    isMetricsSectionPath(pathname)
    || fluentMigrationPrefixes.some((prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`))
    || (pathname.startsWith('/agentops/runs/') && (
      pathname.endsWith('/failure-diagnostics') || pathname.endsWith('/monitoring')
    ))
  );
};
