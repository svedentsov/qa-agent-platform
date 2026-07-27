import type { ReactNode } from 'react';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { SIDEBAR_VISIBILITY_STORAGE_PREFIX } from '../../components/containers';
import { CHAT_SIDEBAR_PERSISTENCE_KEY, ChatPage } from './ChatPage';

const mocks = vi.hoisted(() => ({
  sessionId: 'e959add1-47bb-429b-a791-6ad4643a5e04' as string | null,
  sessions: [{
    sessionId: 'e959add1-47bb-429b-a791-6ad4643a5e04',
    chatName: 'Release readiness',
  }] as Array<{ sessionId: string; chatName: string }>,
  isLoading: false,
  navigate: vi.fn(),
  createChat: vi.fn(),
  renameChat: vi.fn(),
  setSearchTerm: vi.fn(),
}));

const SESSION_ID = 'e959add1-47bb-429b-a791-6ad4643a5e04';
const FIRST_CHAT_ID = 'f72faef2-884b-45ba-b21f-bf4dd9b7f725';
let compactViewportChangeListener: ((event: MediaQueryListEvent) => void) | null = null;

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    sessionId: mocks.sessionId,
    navigate: mocks.navigate,
    search: mocks.sessionId ? `?sessionId=${mocks.sessionId}` : '',
  }),
}));

vi.mock('../../hooks/useChatSessions', () => ({
  useChatSessions: () => ({
    sessions: mocks.sessions,
    isLoading: mocks.isLoading,
    createChat: mocks.createChat,
    renameChat: mocks.renameChat,
  }),
}));

vi.mock('../../state/useChatSidebarStore', () => ({
  useChatSidebarStore: (
    selector: (state: { setSearchTerm: typeof mocks.setSearchTerm }) => unknown
  ) => selector({ setSearchTerm: mocks.setSearchTerm }),
}));

vi.mock('./ChatSidebar', () => ({
  ChatSidebar: ({
    currentSessionId,
    isOpen,
  }: {
    currentSessionId: string;
    isOpen: boolean;
  }) => (
    <aside
      data-testid="chat-sidebar"
      data-current-session-id={currentSessionId}
      data-open={String(isOpen)}
    >
      Chat history
    </aside>
  ),
}));

vi.mock('./App', () => ({
  App: ({
    isChatSidebarOpen,
    onToggleChatSidebar,
    workspaceLeading,
  }: {
    isChatSidebarOpen: boolean;
    onToggleChatSidebar?: () => void;
    workspaceLeading?: ReactNode;
  }) => (
    <div data-testid="chat-app">
      <header data-testid="shared-chat-header">
        Release readiness
        <button
          type="button"
          onClick={onToggleChatSidebar}
          aria-label={isChatSidebarOpen ? 'Скрыть историю чатов' : 'Показать историю чатов'}
        >
          Toggle
        </button>
      </header>
      <div data-testid="chat-workspace">
        {workspaceLeading}
        <main data-testid="chat-main">Messages</main>
      </div>
    </div>
  ),
}));

vi.mock('../../pages/WelcomePage', () => ({
  WelcomePage: ({ onCreateChat }: { onCreateChat?: () => void }) => (
    <div>
      Welcome
      {onCreateChat && (
        <button type="button" onClick={onCreateChat}>+ Новый чат</button>
      )}
    </div>
  ),
}));

describe('ChatPage active session layout', () => {
  const originalMatchMedia = window.matchMedia;

  beforeAll(() => {
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: vi.fn().mockReturnValue({
        matches: false,
        media: '',
        onchange: null,
        addListener: vi.fn(),
        removeListener: vi.fn(),
        addEventListener: vi.fn((
          eventName: string,
          listener: (event: MediaQueryListEvent) => void
        ) => {
          if (eventName === 'change') {
            compactViewportChangeListener = listener;
          }
        }),
        removeEventListener: vi.fn(),
        dispatchEvent: vi.fn(),
      }),
    });
  });

  beforeEach(() => {
    compactViewportChangeListener = null;
    mocks.sessionId = SESSION_ID;
    mocks.sessions = [{
      sessionId: SESSION_ID,
      chatName: 'Release readiness',
    }];
    mocks.isLoading = false;
    window.localStorage.clear();
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  afterAll(() => {
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: originalMatchMedia,
    });
  });

  it('passes the chat sidebar into the workspace below the shared header', () => {
    render(<ChatPage />);

    const chatApp = screen.getByTestId('chat-app');
    const header = screen.getByTestId('shared-chat-header');
    const workspace = screen.getByTestId('chat-workspace');
    const sidebar = screen.getByTestId('chat-sidebar');
    const chatMain = screen.getByTestId('chat-main');

    expect(chatApp.firstElementChild).toBe(header);
    expect(header.nextElementSibling).toBe(workspace);
    expect(workspace.contains(sidebar)).toBe(true);
    expect(workspace.lastElementChild).toBe(chatMain);
    expect(
      sidebar.compareDocumentPosition(chatMain) & Node.DOCUMENT_POSITION_FOLLOWING
    ).toBeTruthy();
    expect(sidebar.getAttribute('data-current-session-id')).toBe(SESSION_ID);
    expect(sidebar.getAttribute('data-open')).toBe('true');
  });

  it('closes the open sidebar when the viewport enters the compact breakpoint', () => {
    render(<ChatPage />);

    expect(screen.getByTestId('chat-sidebar').getAttribute('data-open')).toBe('true');
    expect(compactViewportChangeListener).not.toBeNull();

    act(() => {
      compactViewportChangeListener?.({ matches: true } as MediaQueryListEvent);
    });

    const collapsedSidebar = screen.getByTestId('chat-sidebar');
    const collapsedSidebarLayer = collapsedSidebar.parentElement;

    expect(collapsedSidebar.getAttribute('data-open')).toBe('false');
    expect(collapsedSidebarLayer).not.toBeNull();
    expect(collapsedSidebarLayer?.getAttribute('aria-hidden')).toBe('true');
    expect(collapsedSidebarLayer?.hasAttribute('inert')).toBe(true);
  });

  it('restores the saved chat history visibility after remounting', () => {
    const firstRender = render(<ChatPage />);

    fireEvent.click(screen.getByRole('button', { name: 'Скрыть историю чатов' }));
    expect(screen.getByTestId('chat-sidebar').getAttribute('data-open')).toBe('false');
    expect(window.localStorage.getItem(
      `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${CHAT_SIDEBAR_PERSISTENCE_KEY}`,
    )).toBe('false');

    firstRender.unmount();
    render(<ChatPage />);

    expect(screen.getByTestId('chat-sidebar').getAttribute('data-open')).toBe('false');
    fireEvent.click(screen.getByRole('button', { name: 'Показать историю чатов' }));
    expect(screen.getByTestId('chat-sidebar').getAttribute('data-open')).toBe('true');
    expect(window.localStorage.getItem(
      `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${CHAT_SIDEBAR_PERSISTENCE_KEY}`,
    )).toBe('true');
  });

  it('creates the first chat from the welcome screen when history is persisted closed', async () => {
    mocks.sessionId = null;
    mocks.sessions = [];
    mocks.createChat.mockResolvedValue({ sessionId: FIRST_CHAT_ID });
    window.localStorage.setItem(
      `${SIDEBAR_VISIBILITY_STORAGE_PREFIX}${CHAT_SIDEBAR_PERSISTENCE_KEY}`,
      'false',
    );

    render(<ChatPage />);

    const sidebarLayer = screen.getByTestId('chat-sidebar').parentElement;
    expect(sidebarLayer?.hasAttribute('inert')).toBe(true);

    fireEvent.click(screen.getByRole('button', { name: '+ Новый чат' }));

    await waitFor(() => {
      expect(mocks.createChat).toHaveBeenCalledTimes(1);
      expect(mocks.setSearchTerm).toHaveBeenCalledWith('');
      expect(mocks.navigate).toHaveBeenCalledWith(`/chat?sessionId=${FIRST_CHAT_ID}`);
    });
  });
});
