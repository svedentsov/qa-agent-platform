import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../../api';
import { agentOpsGovernanceApi } from './agentOpsGovernanceApi';

vi.mock('../../../../api', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    patch: vi.fn(),
  },
}));

describe('alerts and escalations API', () => {
  afterEach(() => {
    vi.clearAllMocks();
  });

  it('loads workspace with cleaned query params', async () => {
    vi.mocked(api.get).mockResolvedValue({
      data: {
        rules: [],
        escalationChains: [],
        recentAlerts: [],
        ruleSets: [],
        summary: {
          totalRules: 0,
          activeRules: 0,
          criticalRules: 0,
          escalationChains: 0,
          activeAlerts: 0,
          pendingConfirmation: 0,
        },
        severities: [],
        statuses: [],
        sourceTypes: [],
        pageMeta: { offset: 0, limit: 25, total: 0, hasMore: false },
      },
    });

    await agentOpsGovernanceApi.getAlertsEscalationsWorkspace({
      query: ' hallucination ',
      sourceType: '',
      ruleSeverity: 'critical',
      activeOnly: true,
      limit: 25,
    });

    expect(api.get).toHaveBeenCalledWith('/agentops/alerts-escalations/workspace', {
      params: {
        query: 'hallucination',
        ruleSeverity: 'critical',
        activeOnly: true,
        limit: 25,
      },
    });
  });

  it('updates rule metadata and acknowledges alerts through workspace endpoints', async () => {
    vi.mocked(api.put).mockResolvedValue({ data: { id: 'rule-meta-1', displayName: 'Risk' } });
    vi.mocked(api.post).mockResolvedValue({ data: { id: 'alert-1', status: 'acknowledged' } });

    await agentOpsGovernanceApi.updateAlertsEscalationsRule('rule-meta-1', {
      displayName: 'Risk',
      severity: 'critical',
      routingTarget: '#qa-alerts',
      escalationDelayMinutes: 15,
      active: true,
    });
    await agentOpsGovernanceApi.acknowledgeAlert('alert-1', { actor: 'qa-owner' });

    expect(api.put).toHaveBeenCalledWith('/agentops/alerts-escalations/rules/rule-meta-1', {
      displayName: 'Risk',
      severity: 'critical',
      routingTarget: '#qa-alerts',
      escalationDelayMinutes: 15,
      active: true,
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/alerts/alert-1/acknowledge', {
      actor: 'qa-owner',
    });
  });

  it('runs dry-run and sends lifecycle actions to concrete alert endpoints', async () => {
    vi.mocked(api.post).mockResolvedValue({ data: { candidateCount: 1, candidates: [] } });

    await agentOpsGovernanceApi.dryRunAlertsEscalationsRules({ scorecardId: 'scorecard-1' });
    await agentOpsGovernanceApi.assignAlert('alert-1', { actor: 'lead', assignee: 'qa-owner' });
    await agentOpsGovernanceApi.snoozeAlert('alert-1', { actor: 'lead', snoozeUntil: '2026-05-16T10:00:00Z' });
    await agentOpsGovernanceApi.commentAlert('alert-1', { actor: 'lead', comment: 'Проверяем первопричину' });
    await agentOpsGovernanceApi.createEvaluationAlertIncident('alert-1', { actor: 'lead', comment: 'Эскалируем как инцидент' });

    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/rules/dry-run', {
      scorecardId: 'scorecard-1',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/alerts/alert-1/assign', {
      actor: 'lead',
      assignee: 'qa-owner',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/alerts/alert-1/snooze', {
      actor: 'lead',
      snoozeUntil: '2026-05-16T10:00:00Z',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/alerts/alert-1/comments', {
      actor: 'lead',
      comment: 'Проверяем первопричину',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/evaluation-alerts/alerts/alert-1/incident', {
      actor: 'lead',
      comment: 'Эскалируем как инцидент',
    });
  });

  it('toggles rule metadata and creates or updates escalation chains', async () => {
    vi.mocked(api.patch).mockResolvedValue({ data: { id: 'rule-meta-1', active: false } });
    vi.mocked(api.post).mockResolvedValue({ data: { id: 'chain-1', name: 'QA escalation' } });
    vi.mocked(api.put).mockResolvedValue({ data: { id: 'chain-1', name: 'QA escalation' } });

    await agentOpsGovernanceApi.updateAlertsEscalationsRuleEnabled('rule-meta-1', {
      active: false,
      sourceType: 'metric_rule',
      sourceRuleId: 'source-rule-1',
      displayName: 'Risk',
    });
    await agentOpsGovernanceApi.createEscalationChain({
      code: 'qa-escalation',
      name: 'QA escalation',
      primaryChannel: '#qa-alerts',
      active: true,
    });
    await agentOpsGovernanceApi.updateEscalationChain('chain-1', {
      name: 'QA escalation',
      primaryChannel: '#qa-alerts',
      active: true,
    });

    expect(api.patch).toHaveBeenCalledWith('/agentops/alerts-escalations/rules/rule-meta-1/enabled', {
      active: false,
      sourceType: 'metric_rule',
      sourceRuleId: 'source-rule-1',
      displayName: 'Risk',
    });
    expect(api.post).toHaveBeenCalledWith('/agentops/alerts-escalations/escalation-chains', {
      code: 'qa-escalation',
      name: 'QA escalation',
      primaryChannel: '#qa-alerts',
      active: true,
    });
    expect(api.put).toHaveBeenCalledWith('/agentops/alerts-escalations/escalation-chains/chain-1', {
      name: 'QA escalation',
      primaryChannel: '#qa-alerts',
      active: true,
    });
  });
});
