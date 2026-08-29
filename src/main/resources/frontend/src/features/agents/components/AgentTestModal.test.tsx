import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../api';
import { platformToast } from '../../../components';
import type { AgentDefinition } from '../types';
import { AgentTestModal } from './AgentTestModal';

const agent: AgentDefinition = {
  name: 'test-case-generator',
  description: 'Генерирует тест-кейсы',
  implementationClass: 'TestCaseGenerator',
  level: 'L3',
  category: 'TESTING',
};

const renderModal = (onClose = vi.fn()) => {
  const queryClient = new QueryClient({
    defaultOptions: { mutations: { retry: false }, queries: { retry: false } },
  });
  return {
    onClose,
    ...render(
      <QueryClientProvider client={queryClient}>
        <AgentTestModal isOpen onClose={onClose} agent={agent} />
      </QueryClientProvider>,
    ),
  };
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('AgentTestModal', () => {
  it('uses the global modal and keeps invalid JSON inside the form flow', async () => {
    const user = userEvent.setup();
    const toastError = vi.spyOn(platformToast, 'error').mockReturnValue('toast-id');
    const testAgent = vi.spyOn(api, 'testAgent');
    const { container } = renderModal();

    expect(screen.getByRole('dialog', { name: 'Тестирование: test-case-generator' })).toBeTruthy();
    const args = screen.getByLabelText('Аргументы (JSON)');
    fireEvent.change(args, { target: { value: '{broken' } });
    await user.click(screen.getByRole('button', { name: 'Запустить' }));

    expect(toastError).toHaveBeenCalled();
    expect(testAgent).not.toHaveBeenCalled();
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('submits parsed arguments and renders the result', async () => {
    const user = userEvent.setup();
    vi.spyOn(platformToast, 'success').mockReturnValue('toast-id');
    const testAgent = vi.spyOn(api, 'testAgent').mockResolvedValue({
      agentName: agent.name,
      status: 'SUCCESS',
      summary: 'Готово',
      details: { generated_files: { 'result.txt': 'passed' } },
    });
    renderModal();

    fireEvent.change(screen.getByLabelText('Аргументы (JSON)'), {
      target: { value: '{"projectId":"qa"}' },
    });
    await user.click(screen.getByRole('button', { name: 'Запустить' }));

    await waitFor(() => expect(testAgent).toHaveBeenCalledWith(agent.name, { projectId: 'qa' }));
    expect(await screen.findByText('result.txt')).toBeTruthy();
    expect(screen.getByText('passed')).toBeTruthy();
  });
});
