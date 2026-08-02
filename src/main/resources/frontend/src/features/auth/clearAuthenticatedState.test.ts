import { afterEach, describe, expect, it, vi } from 'vitest';
import { useModelsStore } from '../models/useModelsStore';
import { useSessionStore } from '../../state/sessionStore';
import { useStreamingStore } from '../../state/streamingStore';
import { clearAuthenticatedClientState } from './clearAuthenticatedState';

describe('clearAuthenticatedClientState', () => {
  afterEach(() => {
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  it('clears server-derived caches, persisted session ids and legacy identity claims', () => {
    const cache = { clear: vi.fn() };
    const controller = new AbortController();
    useSessionStore.setState({ currentSessionId: 'current', lastActiveSessionId: 'last' });
    useStreamingStore.setState({ abortControllers: new Map([['message', controller]]) });
    useModelsStore.setState({ activePullTaskId: 'task-42', isPulling: true });
    for (const key of [
      'user.profile', 'user.roles', 'user.permissions', 'agentops.permissions',
      'identity.projectIds', 'identity.tenantIds', 'chat-session-storage', 'models-store',
      'qa-assistant.workspace-id', 'agents.customAgents.v1',
      'qa-agent-platform:data-tools-history', 'tms_generation_history',
      'agentops:evaluation-alerts:saved-views', 'ai-agent-testing.selected-agent',
      'ai-agent-testing.scenario-coverage-matrix.view', 'chat.selectedModelName',
      'schedule.timeline.view.v1', 'toggle-group:/projects/project-42:list,board',
    ]) window.localStorage.setItem(key, 'sensitive');
    window.sessionStorage.setItem('qa-assistant:pending-start:test', 'sensitive');
    window.sessionStorage.setItem('requirementMatchingTask_project-42', 'sensitive');
    window.sessionStorage.setItem('knowledge-tree-scroll:space-42', 'sensitive');
    window.sessionStorage.setItem('knowledge-tree-collapsed:space-42', 'sensitive');
    window.sessionStorage.setItem(
      'push-quality:row-command:v2:run-42:row-7',
      'sensitive',
    );
    window.localStorage.setItem('ui-theme-storage', 'preference');
    window.localStorage.setItem('sidebar-state', 'preference');

    clearAuthenticatedClientState(cache);

    expect(cache.clear).toHaveBeenCalledTimes(1);
    expect(controller.signal.aborted).toBe(true);
    expect(useSessionStore.getState()).toMatchObject({ currentSessionId: null, lastActiveSessionId: null });
    expect(useModelsStore.getState()).toMatchObject({ activePullTaskId: null, isPulling: false, models: [] });
    expect(window.localStorage.getItem('user.roles')).toBeNull();
    expect(window.localStorage.getItem('chat-session-storage')).toBeNull();
    expect(window.localStorage.getItem('models-store')).toBeNull();
    expect(window.localStorage.getItem('agents.customAgents.v1')).toBeNull();
    expect(window.localStorage.getItem('qa-agent-platform:data-tools-history')).toBeNull();
    expect(window.localStorage.getItem('tms_generation_history')).toBeNull();
    expect(window.localStorage.getItem('agentops:evaluation-alerts:saved-views')).toBeNull();
    expect(window.localStorage.getItem('schedule.timeline.view.v1')).toBeNull();
    expect(window.localStorage.getItem('ai-agent-testing.scenario-coverage-matrix.view')).toBeNull();
    expect(window.localStorage.getItem('toggle-group:/projects/project-42:list,board')).toBeNull();
    expect(window.sessionStorage.getItem('qa-assistant:pending-start:test')).toBeNull();
    expect(window.sessionStorage.getItem('requirementMatchingTask_project-42')).toBeNull();
    expect(window.sessionStorage.getItem('knowledge-tree-scroll:space-42')).toBeNull();
    expect(window.sessionStorage.getItem('knowledge-tree-collapsed:space-42')).toBeNull();
    expect(window.sessionStorage.getItem(
      'push-quality:row-command:v2:run-42:row-7',
    )).toBeNull();
    expect(window.localStorage.getItem('ui-theme-storage')).toBe('preference');
    expect(window.localStorage.getItem('sidebar-state')).toBe('preference');
  });
});
