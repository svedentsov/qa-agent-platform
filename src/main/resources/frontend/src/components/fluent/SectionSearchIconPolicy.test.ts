import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const policyStyles = readFileSync(
  join(process.cwd(), 'src/components/fluent/SectionSearchIconPolicy.module.css'),
  'utf8',
);

const sectionShellSources = [
  'src/features/agents/AgentsSectionShell.tsx',
  'src/features/ai-agent-testing/AgentTestingSectionShell.tsx',
  'src/features/agentops/navigation/MetricsSectionShell.tsx',
].map((path) => readFileSync(join(process.cwd(), path), 'utf8'));

describe('section search icon policy', () => {
  it('removes both Fluent and Lucide decorative search icons', () => {
    expect(policyStyles).toContain('.fui-SearchBox__contentBefore');
    expect(policyStyles).toContain('svg.lucide-search');
    expect(policyStyles.match(/display:\s*none/g)).toHaveLength(2);
  });

  it('is enabled for Testing Agents, Agents, and Metrics section shells', () => {
    sectionShellSources.forEach((source) => {
      expect(source).toContain('SectionSearchIconPolicy.module.css');
      expect(source).toContain('searchIconPolicyStyles.withoutDecorativeSearchIcons');
    });
  });
});
