import { useModelsStore } from '../models/useModelsStore';
import { useNotificationStore } from '../../state/notificationStore';
import { useSessionStore } from '../../state/sessionStore';
import { useStreamingStore, STREAM_DESCRIPTOR_STORAGE_KEY } from '../../state/streamingStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useFileSelectionStore } from '../../state/useFileSelectionStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useScrollPositionStore } from '../../state/useScrollPositionStore';

const AUTH_SCOPED_LOCAL_STORAGE_KEYS = [
  'user.profile',
  'user.roles',
  'user.permissions',
  'agentops.permissions',
  'identity.projectIds',
  'identity.tenantIds',
  'chat-session-storage',
  'models-store',
  'qa-assistant.workspace-id',
  'agents.customAgents.v1',
  'qa-agent-platform:data-tools-history',
  'tms_generation_history',
  'agentops:evaluation-alerts:saved-views',
  'ai-agent-testing.selected-agent',
  'ai-agent-testing.scenario-coverage-matrix.view',
  'chat.selectedModelName',
  'schedule.timeline.view.v1',
];

const AUTH_SCOPED_LOCAL_STORAGE_PREFIXES = ['toggle-group:'];

const AUTH_SCOPED_SESSION_STORAGE_PREFIXES = [
  'qa-assistant:',
  'requirementMatchingTask_',
  'knowledge-tree-scroll:',
  'knowledge-tree-collapsed:',
  'push-quality:',
];

const removeKeys = (storage: Storage, keys: string[]) => {
  for (const key of keys) {
    try {
      storage.removeItem(key);
    } catch {
      // Browser privacy modes can make a Storage object present but unusable.
    }
  }
};

const listStorageKeys = (storage: Storage): string[] => (
  Array.from({ length: storage.length }, (_, index) => storage.key(index))
    .filter((key): key is string => Boolean(key))
);

const removeAuthScopedLocalStorage = () => {
  try {
    const prefixedKeys = listStorageKeys(window.localStorage)
      .filter((key) => AUTH_SCOPED_LOCAL_STORAGE_PREFIXES.some((prefix) => key.startsWith(prefix)));
    removeKeys(
      window.localStorage,
      [...AUTH_SCOPED_LOCAL_STORAGE_KEYS, ...prefixedKeys],
    );
  } catch {
    // In-memory stores are still reset above.
  }
};

const removeAuthScopedSessionStorage = () => {
  try {
    const keys = listStorageKeys(window.sessionStorage);
    removeKeys(
      window.sessionStorage,
      keys.filter((key) => (
        key === STREAM_DESCRIPTOR_STORAGE_KEY
        || AUTH_SCOPED_SESSION_STORAGE_PREFIXES.some((prefix) => key.startsWith(prefix))
      )),
    );
  } catch {
    // In-memory stores are still reset below.
  }
};

/** Clears data that must never cross an authenticated user boundary. */
export const clearAuthenticatedClientState = (queryCache?: { clear: () => void }): void => {
  queryCache?.clear();

  const streaming = useStreamingStore.getState();
  streaming.abortControllers.forEach((controller) => controller.abort());
  streaming.clearStreamDescriptors();
  useStreamingStore.setState({
    activeStreams: new Map(),
    abortControllers: new Map(),
    streamDescriptors: new Map(),
  });

  useSessionStore.setState({ currentSessionId: null, lastActiveSessionId: null });
  useNotificationStore.setState({ notifications: new Set() });
  useFileSelectionStore.setState({ selections: new Map() });
  useScrollPositionStore.setState({ positions: new Map() });
  useChatSidebarStore.setState({ searchTerm: '' });
  usePageTitleStore.setState({ title: null, toolbarComponent: null });
  useModelsStore.setState({
    models: [],
    isPulling: false,
    pullProgress: null,
    searchTerm: '',
    activePullTaskId: null,
  });

  if (typeof window === 'undefined') return;
  removeAuthScopedLocalStorage();
  removeAuthScopedSessionStorage();
};
