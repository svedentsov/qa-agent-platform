import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../api';
import { platformToast } from '../../../components';
import { RouterProvider } from '../../../hooks/useRouter';
import type { OllamaModel } from '../../../types';
import type { SkillRecord } from '../../skills';
import { CUSTOM_AGENTS_STORAGE_KEY, type CustomAgentRecord } from '../customAgents';
import { AgentBuilderPage } from './AgentBuilderPage';

const skillLibraryMock = vi.hoisted(() => ({
  skills: [] as SkillRecord[],
  loadSkills: vi.fn(),
  readSkills: vi.fn(),
}));

vi.mock('../../skills', () => ({
  SKILLS_CHANGED_EVENT: 'agents.skills.changed.test',
  loadSkills: skillLibraryMock.loadSkills,
  readSkills: skillLibraryMock.readSkills,
}));

const model: OllamaModel = {
  name: 'llama3.2:latest',
  model: 'llama3.2:latest',
  modified_at: '2026-08-23T10:00:00.000Z',
  size: 2_048,
  digest: 'sha256:test',
  details: {
    parent_model: '',
    format: 'gguf',
    family: 'llama',
    families: ['llama'],
    parameter_size: '3B',
    quantization_level: 'Q4_K_M',
  },
};

const skill: SkillRecord = {
  id: 'skill-1',
  slug: 'test-design',
  name: 'Проектирование тестов',
  description: 'Готовит проверяемые сценарии',
  skillMd: '# Test design',
  sourceType: 'manual',
  status: 'active',
  visibility: 'workspace',
  version: '1.0.0',
  validationStatus: 'valid',
  validationMessages: [],
  attachedAgentsCount: 0,
  files: [],
  versions: [],
  bindings: [],
  createdAt: '2026-08-23T10:00:00.000Z',
  updatedAt: '2026-08-23T10:00:00.000Z',
};

const existingAgent: CustomAgentRecord = {
  id: 'custom-agent-1',
  name: 'Агент регрессии',
  description: 'Проверяет регрессию',
  prompt: 'Проверь изменения',
  modelName: model.name,
  skillIds: [skill.id],
  createdAt: '2026-08-23T10:00:00.000Z',
  updatedAt: '2026-08-23T10:00:00.000Z',
};

const renderPage = (path = '/agents/builder') => {
  window.history.replaceState({}, '', path);
  return render(
    <RouterProvider>
      <AgentBuilderPage />
    </RouterProvider>,
  );
};

beforeEach(() => {
  window.localStorage.clear();
  skillLibraryMock.skills = [skill];
  skillLibraryMock.readSkills.mockReset().mockImplementation(() => skillLibraryMock.skills);
  skillLibraryMock.loadSkills.mockReset().mockImplementation(async () => skillLibraryMock.skills);
  vi.spyOn(api, 'getModels').mockResolvedValue([model]);
  vi.spyOn(api, 'updateCustomAgentSkillBindings').mockResolvedValue([]);
  vi.spyOn(platformToast, 'success').mockReturnValue('toast-success');
  vi.spyOn(platformToast, 'warning').mockReturnValue('toast-warning');
  vi.spyOn(platformToast, 'error').mockReturnValue('toast-error');
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('AgentBuilderPage', () => {
  it('selects a model and skill, then saves the complete local draft', async () => {
    const user = userEvent.setup();
    const updateBindings = vi.mocked(api.updateCustomAgentSkillBindings);
    const { container } = renderPage();

    await user.type(screen.getByLabelText('Имя агента'), 'Агент качества');
    await user.click(screen.getByRole('button', { name: 'Авто' }));

    expect(await screen.findByRole('dialog', { name: 'Выбор модели' })).toBeTruthy();
    await user.click(await screen.findByRole('option', { name: /llama3\.2:latest/ }));
    expect(screen.queryByRole('dialog', { name: 'Выбор модели' })).toBeNull();
    expect(screen.getByTestId('agent-builder-selected-model').textContent).toBe(model.name);

    await user.click(screen.getByRole('button', { name: 'Добавить скилы' }));
    await user.click(screen.getByRole('checkbox', { name: /Проектирование тестов/ }));
    await user.click(screen.getByTestId('agent-builder-save'));

    await waitFor(() => expect(updateBindings).toHaveBeenCalledTimes(1));
    const savedAgents = JSON.parse(window.localStorage.getItem(CUSTOM_AGENTS_STORAGE_KEY) ?? '[]') as CustomAgentRecord[];
    expect(savedAgents).toHaveLength(1);
    expect(savedAgents[0]).toMatchObject({
      name: 'Агент качества',
      modelName: model.name,
      skillIds: [skill.id],
    });
    expect(updateBindings).toHaveBeenCalledWith(savedAgents[0].id, {
      skills: [{ skillId: skill.id, enabled: true }],
    });
    expect(platformToast.success).toHaveBeenCalledWith('Агент сохранён');
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('requires an application confirmation before closing a dirty draft', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.type(screen.getByLabelText('Имя агента'), 'Несохранённый агент');
    await user.click(screen.getByTestId('agent-builder-close'));
    expect(screen.getByRole('dialog', { name: 'Закрыть конструктор?' })).toBeTruthy();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog', { name: 'Закрыть конструктор?' })).toBeNull();
    expect((screen.getByLabelText('Имя агента') as HTMLInputElement).value).toBe('Несохранённый агент');

    await user.click(screen.getByTestId('agent-builder-close'));
    await user.click(screen.getByRole('button', { name: 'Закрыть без сохранения' }));
    await waitFor(() => expect(window.location.pathname).toBe('/agents'));
  });

  it('deletes an existing agent only after explicit confirmation', async () => {
    const user = userEvent.setup();
    window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify([existingAgent]));
    renderPage(`/agents/builder/${existingAgent.id}`);

    await user.click(screen.getByLabelText('Дополнительные параметры'));
    await user.click(await screen.findByRole('menuitem', { name: 'Удалить агента' }));
    expect(screen.getByRole('dialog', { name: `Удалить агента «${existingAgent.name}»?` })).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Удалить агента' }));
    await waitFor(() => expect(window.location.pathname).toBe('/agents'));
    expect(JSON.parse(window.localStorage.getItem(CUSTOM_AGENTS_STORAGE_KEY) ?? '[]')).toEqual([]);
    expect(platformToast.success).toHaveBeenCalledWith('Агент удалён');
  });

  it('runs a test task once and renders the runtime response', async () => {
    const user = userEvent.setup();
    const testCustomAgent = vi.spyOn(api, 'testCustomAgent').mockResolvedValue({
      answer: 'Проверка завершена',
      renderedPrompt: 'system prompt',
      promptTokens: 10,
      completionTokens: 4,
      totalTokens: 14,
      durationMs: 250,
      modelName: model.name,
      createdAt: '2026-08-23T10:00:00.000Z',
      runId: 'run-1',
    });
    renderPage();

    await user.type(screen.getByLabelText('Имя агента'), 'Тестовый агент');
    await user.click(screen.getByTestId('agent-builder-test-toggle'));
    fireEvent.change(screen.getByLabelText('Тестовая задача для агента'), {
      target: { value: 'Проверь форму' },
    });
    await user.click(screen.getByTestId('agent-builder-test-send'));

    await waitFor(() => expect(testCustomAgent).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Проверка завершена')).toBeTruthy();
    expect(screen.getByText('запуск run-1')).toBeTruthy();
  });
});
