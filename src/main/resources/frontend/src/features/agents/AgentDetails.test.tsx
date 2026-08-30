import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { AgentDetails } from './AgentDetails';
import type { AgentDefinition } from './types';

const apiMocks = vi.hoisted(() => ({
  getPromptContent: vi.fn(),
  savePrompt: vi.fn(),
  resetPrompt: vi.fn(),
  getAgentExecutionStats: vi.fn(),
  getAgentExecutionHistory: vi.fn(),
  testAgent: vi.fn(),
}));

vi.mock('../../api', () => ({ api: apiMocks }));

const agent: AgentDefinition = {
  name: 'test-case-generator',
  description: 'Генерирует тест-кейсы',
  implementationClass: 'TestCaseGenerator',
  level: 'L3',
  category: 'TESTING',
};

const renderDetails = () => {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <AgentDetails agent={agent} onBack={vi.fn()} />
    </QueryClientProvider>,
  );
};

beforeEach(() => {
  apiMocks.getPromptContent.mockResolvedValue('Original prompt');
  apiMocks.savePrompt.mockResolvedValue(undefined);
  apiMocks.resetPrompt.mockResolvedValue(undefined);
  apiMocks.getAgentExecutionStats.mockResolvedValue({
    totalRuns: 0,
    successCount: 0,
    failureCount: 0,
    successRate: 0,
  });
  apiMocks.getAgentExecutionHistory.mockResolvedValue([]);
  usePageTitleStore.setState({ title: null, toolbarComponent: null });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  usePageTitleStore.setState({ title: null, toolbarComponent: null });
});

describe('AgentDetails', () => {
  it('uses keyboard-ready platform tabs and renders the selected panel without inline styles', async () => {
    const user = userEvent.setup();
    const { container } = renderDetails();

    const prompt = await screen.findByRole('textbox', { name: 'Промпт агента test-case-generator' }) as HTMLTextAreaElement;
    expect(prompt.value).toBe('Original prompt');
    const promptTab = screen.getByRole('tab', { name: 'Промпт' });
    promptTab.focus();
    await user.keyboard('{ArrowRight}');

    expect(screen.getByRole('tab', { name: 'Статистика' }).getAttribute('aria-selected')).toBe('true');
    expect(await screen.findByText('Последние запуски')).toBeTruthy();
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('uses the shared guarded modal for destructive prompt reset', async () => {
    const user = userEvent.setup();
    renderDetails();

    await screen.findByRole('textbox', { name: 'Промпт агента test-case-generator' });
    await waitFor(() => expect(usePageTitleStore.getState().toolbarComponent).toBeTruthy());
    const toolbar = usePageTitleStore.getState().toolbarComponent;
    render(<>{toolbar}</>);

    await user.click(screen.getByRole('button', { name: 'Сбросить' }));
    const dialog = screen.getByRole('dialog', { name: 'Сбросить промпт?' });
    expect(dialog).toBeTruthy();
    await user.click(within(dialog).getByRole('button', { name: 'Сбросить' }));

    await waitFor(() => expect(apiMocks.resetPrompt).toHaveBeenCalledWith('test-case-generator'));
  });
});
