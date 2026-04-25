import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { AgentEvaluationOverviewResponse, RecommendationResponse } from '../../types';
import { AgentEvaluationWorkspace } from './AgentEvaluationWorkspace';

const overview: AgentEvaluationOverviewResponse = {
  summary: {
    totalAgents: 4,
    passCount: 2,
    warnCount: 1,
    failCount: 1,
    blockedCount: 0,
  },
  agents: [
    {
      scorecardId: 'score-1',
      projectId: 'project-1',
      agentName: 'support-agent',
      agentLevel: 'L3',
      score: 91.2,
      verdict: 'PASS',
      lastCalculatedAt: '2026-04-24T10:00:00.000Z',
    },
    {
      scorecardId: 'score-2',
      projectId: 'project-1',
      agentName: 'content-agent',
      agentLevel: 'L2',
      score: 58.4,
      verdict: 'FAIL',
      lastCalculatedAt: '2026-04-24T09:00:00.000Z',
    },
  ],
};

const recommendations: RecommendationResponse[] = [
  {
    id: 'rec-1',
    priority: 'HIGH',
    title: 'Улучшить покрытие тестами',
    description: 'Добавить сценарии на граничные ответы.',
    status: 'open',
    createdAt: '2026-04-24T10:00:00.000Z',
    updatedAt: '2026-04-24T10:00:00.000Z',
  },
];

describe('AgentEvaluationWorkspace', () => {
  afterEach(cleanup);

  it('renders summary, agent rows and recommendations', () => {
    render(<AgentEvaluationWorkspace overview={overview} recommendations={recommendations} />);

    expect(screen.getByText('50.0%')).toBeTruthy();
    expect(screen.getByText('support-agent')).toBeTruthy();
    expect(screen.getByText('content-agent')).toBeTruthy();
    expect(screen.getByText('Улучшить покрытие тестами')).toBeTruthy();
  });

  it('renders empty recommendation state', () => {
    render(<AgentEvaluationWorkspace overview={overview} recommendations={[]} />);

    expect(screen.getByText('Для выбранных агентов нет открытых рекомендаций.')).toBeTruthy();
  });

  it('renders empty agent state without broken pagination range', () => {
    render(
      <AgentEvaluationWorkspace
        overview={{
          summary: {
            totalAgents: 0,
            passCount: 0,
            warnCount: 0,
            failCount: 0,
            blockedCount: 0,
          },
          agents: [],
          pageMeta: {
            offset: 0,
            limit: 50,
            returned: 0,
            hasMore: false,
          },
        }}
        recommendations={[]}
      />
    );

    expect(screen.getByText('Нет рассчитанных оценок для выбранных фильтров.')).toBeTruthy();
    expect(screen.getByText('0-0')).toBeTruthy();
  });
});
