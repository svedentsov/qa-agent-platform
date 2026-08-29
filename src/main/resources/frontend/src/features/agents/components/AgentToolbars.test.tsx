import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AgentDefinition } from '../types';
import { useAgentsPageStore } from '../useAgentsPageStore';
import { AgentDetailsToolbar } from './AgentDetailsToolbar';
import { AgentHistoryPageToolbar } from './AgentHistoryPageToolbar';
import { AgentsPageToolbar } from './AgentsPageToolbar';

const agent: AgentDefinition = {
  name: 'test-case-generator',
  description: 'Генерирует тест-кейсы',
  implementationClass: 'TestCaseGenerator',
  level: 'L3',
  category: 'TESTING',
};

beforeEach(() => {
  useAgentsPageStore.setState({
    searchTerm: '',
    levelFilter: 'ALL',
    categoryFilter: 'ALL',
    allAgents: [agent],
    categories: [{
      name: 'TESTING',
      displayName: 'Тестирование',
      description: 'Агенты тестирования',
      color: 'semantic',
      icon: 'test',
      agentCount: 1,
    }],
    error: null,
  });
});

afterEach(() => {
  cleanup();
  useAgentsPageStore.getState().resetFilters();
  vi.restoreAllMocks();
});

describe('Agent platform toolbars', () => {
  it('keeps catalog search, level tabs and category select connected to state', async () => {
    const user = userEvent.setup();
    const { container } = render(<AgentsPageToolbar />);

    await user.type(screen.getByRole('searchbox', { name: 'Поиск агентов' }), 'generator');
    await user.click(screen.getByRole('tab', { name: 'L3' }));
    await user.selectOptions(screen.getByLabelText('Категория'), 'TESTING');

    expect(useAgentsPageStore.getState().searchTerm).toBe('generator');
    expect(useAgentsPageStore.getState().levelFilter).toBe('L3');
    expect(useAgentsPageStore.getState().categoryFilter).toBe('TESTING');
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('supports keyboard-ready run/build tabs and explicit save state', async () => {
    const user = userEvent.setup();
    const setViewMode = vi.fn();
    const onSave = vi.fn();
    render(
      <AgentDetailsToolbar
        agent={agent}
        onBack={vi.fn()}
        viewMode="build"
        setViewMode={setViewMode}
        activeTab="prompt"
        isDirty
        onSave={onSave}
      />,
    );

    expect(screen.getByRole('tab', { name: 'Сборка' }).getAttribute('aria-selected')).toBe('true');
    await user.click(screen.getByRole('tab', { name: 'Запуск' }));
    expect(setViewMode).toHaveBeenCalledWith('run');
    await user.click(screen.getByRole('button', { name: 'Сохранить' }));
    expect(onSave).toHaveBeenCalledOnce();
  });

  it('renders history actions without inline layout styles', async () => {
    const user = userEvent.setup();
    const onClearFilter = vi.fn();
    const onSearchChange = vi.fn();
    const { container } = render(
      <AgentHistoryPageToolbar
        testCaseIdParam="case-1"
        localSearch=""
        onSearchChange={onSearchChange}
        onClearFilter={onClearFilter}
      />,
    );

    await user.click(screen.getByRole('button', { name: 'Сбросить фильтр' }));
    await user.type(screen.getByRole('searchbox', { name: 'Поиск по имени агента' }), 'doctor');

    expect(onClearFilter).toHaveBeenCalledOnce();
    expect(onSearchChange).toHaveBeenCalled();
    expect(container.querySelector('[style]')).toBeNull();
  });
});
