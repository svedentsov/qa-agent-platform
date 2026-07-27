import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TraceabilityLinkDto } from '../../tms/api/traceabilityApi';
import { KnowledgeTraceabilityPanel } from './KnowledgeTraceabilityPanel';

const apiMock = vi.hoisted(() => ({
  getKnowledgePageLinks: vi.fn(),
}));

const navigateMock = vi.hoisted(() => vi.fn());

vi.mock('../../tms/api/traceabilityApi', async (importOriginal) => {
  const original = await importOriginal<typeof import('../../tms/api/traceabilityApi')>();
  return {
    ...original,
    getKnowledgePageLinks: apiMock.getKnowledgePageLinks,
  };
});

vi.mock('../../../hooks/useRouter', () => ({
  useRouter: () => ({ navigate: navigateMock }),
}));

const renderPanel = () => {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <KnowledgeTraceabilityPanel knowledgePageId="knowledge-1" />
    </QueryClientProvider>
  );
};

const link = (): TraceabilityLinkDto => ({
  id: 'link-1',
  sourceEntityType: 'TEST_CASE',
  sourceEntityId: '73bdba90-c94e-42ab-8674-ab545f59298a',
  targetEntityType: 'DOCUMENT',
  targetEntityId: 'document-1',
  linkType: 'DERIVED_FROM',
  strength: 1,
  confidence: 1,
  isManual: true,
  createdAt: '2026-07-27T00:00:00Z',
  createdBy: 'qa-platform-owner',
});

describe('KnowledgeTraceabilityPanel', () => {
  afterEach(() => {
    cleanup();
    apiMock.getKnowledgePageLinks.mockReset();
    navigateMock.mockReset();
  });

  it('shows the exact linked test-case ID and opens its traceability tab', async () => {
    const user = userEvent.setup();
    apiMock.getKnowledgePageLinks.mockResolvedValue([link()]);

    renderPanel();

    const openLink = await screen.findByRole('button', {
      name: 'Открыть тест-кейс 73bdba90-c94e-42ab-8674-ab545f59298a',
    });
    expect(screen.getByText('Тест-кейс 73bdba90-c94e-42ab-8674-ab545f59298a')).toBeTruthy();

    await user.click(openLink);

    expect(navigateMock).toHaveBeenCalledWith(
      '/tms/73bdba90-c94e-42ab-8674-ab545f59298a/edit?tab=traceability'
    );
  });

  it('shows an honest empty state when the page has no TMS links', async () => {
    apiMock.getKnowledgePageLinks.mockResolvedValue([]);

    renderPanel();

    await waitFor(() => {
      expect(screen.getByText('Нет связей с тест-кейсами')).toBeTruthy();
    });
  });
});
