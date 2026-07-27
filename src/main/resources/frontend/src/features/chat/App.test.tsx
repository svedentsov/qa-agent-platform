import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';

const mocks = vi.hoisted(() => ({
  scrollToBottom: vi.fn(),
  scrollToAdjacentTurnMarker: vi.fn(),
  scrollToTurnMarker: vi.fn(),
  registerMessageNode: vi.fn(),
  useChatController: vi.fn(),
  useChatTurnMarkers: vi.fn(),
  toggleContentLayout: vi.fn(),
  toggleGenerationMetrics: vi.fn(),
  handleDragEnter: vi.fn(),
  handleDrop: vi.fn(),
}));

vi.mock('./hooks/useChatController', () => ({
  useChatController: mocks.useChatController,
}));

vi.mock('./hooks/useChatTurnMarkers', () => ({
  useChatTurnMarkers: mocks.useChatTurnMarkers,
}));

vi.mock('../../hooks/useDebounce', () => ({
  useDebounce: (value: string) => value,
}));

vi.mock('../../state/useChatSidebarStore', () => ({
  useChatSidebarStore: (selector: (state: { searchTerm: string }) => unknown) => selector({
    searchTerm: '',
  }),
}));

vi.mock('../../state/useChatPreferencesStore', () => ({
  useChatPreferencesStore: (selector: (state: {
    contentLayout: 'centered';
    showGenerationMetrics: boolean;
    toggleContentLayout: () => void;
    toggleGenerationMetrics: () => void;
  }) => unknown) => selector({
    contentLayout: 'centered',
    showGenerationMetrics: false,
    toggleContentLayout: mocks.toggleContentLayout,
    toggleGenerationMetrics: mocks.toggleGenerationMetrics,
  }),
}));

vi.mock('./components/ChatMessage', () => ({
  ChatMessage: () => (
    <div data-chat-message-meta="true">
      <div data-chat-message-actions="true" />
    </div>
  ),
}));

vi.mock('./components/ChatInput', () => ({
  ChatInput: () => null,
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const messages = [
  {
    id: 'user-1',
    type: 'user',
    text: 'Question',
    createdAt: '2026-06-22T10:00:00.000Z',
  },
  {
    id: 'assistant-1',
    type: 'assistant',
    text: 'Long answer',
    createdAt: '2026-06-22T10:01:00.000Z',
  },
];

const createControllerState = (
  isScrollable: boolean,
  scrollOverrides: Partial<{ isAtTop: boolean; isAtBottom: boolean }> = {},
  stateOverrides: Partial<{ isStreaming: boolean; messages: any[]; branchOptions: any[] }> = {}
) => ({
  state: {
    messages: stateOverrides.messages ?? messages,
    isDragging: false,
    isLoading: false,
    error: null,
    isStreaming: stateOverrides.isStreaming ?? false,
    editingMessageId: null,
    messageBranchInfo: new Map(),
    isFeedbackSending: false,
    isUploading: false,
    uploadFailures: [],
    selectedFileIds: new Set<string>(),
    branchOptions: stateOverrides.branchOptions ?? [],
  },
  actions: {
    handleDragEnter: mocks.handleDragEnter,
    handleDragOver: vi.fn(),
    handleDragLeave: vi.fn(),
    handleDrop: mocks.handleDrop,
    setEditingMessageId: vi.fn(),
    regenerate: vi.fn(),
    updateMessage: vi.fn(),
    deleteMessage: vi.fn(),
    stopStream: vi.fn(),
    selectBranch: vi.fn(),
    sendFeedback: vi.fn(),
    sendMessage: vi.fn(),
    stopGenerating: vi.fn(),
    selectBranchOption: vi.fn(),
    uploadFile: vi.fn(),
    retryUpload: vi.fn(),
    dismissUpload: vi.fn(),
    toggleFileSelection: vi.fn(),
    clearFileSelection: vi.fn(),
  },
  refs: {
    containerRef: { current: null },
    messagesEndRef: { current: null },
  },
  scroll: {
    scrollToBottom: mocks.scrollToBottom,
    scrollByPage: vi.fn(),
    isAtTop: scrollOverrides.isAtTop ?? true,
    isAtBottom: scrollOverrides.isAtBottom ?? false,
    isScrollable,
  },
});

const setupTurnMarkers = (markerCount: number) => {
  mocks.useChatTurnMarkers.mockReturnValue({
    markers: markerCount > 0
      ? [{ id: 'user-1', label: 'Question', scrollTop: 0, active: true }]
      : [],
    registerMessageNode: mocks.registerMessageNode,
    scrollToTurnMarker: mocks.scrollToTurnMarker,
    scrollToAdjacentTurnMarker: mocks.scrollToAdjacentTurnMarker,
    canScrollToPreviousTurn: false,
    canScrollToNextTurn: false,
  });
};

describe('App chat scroll controls', () => {
  const originalResizeObserver = globalThis.ResizeObserver;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
  });

  beforeEach(() => {
    mocks.useChatController.mockReturnValue(createControllerState(true));
    setupTurnMarkers(1);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  it('shows up and down controls for a scrollable chat with one user turn', () => {
    render(<App sessionId="session-1" />);

    const controls = document.querySelector('[class*="chatScrollControls"]');
    expect(controls).not.toBeNull();
    expect(controls?.querySelectorAll('button')).toHaveLength(2);
  });

  it('keeps the vertical scrollbar visible while message actions are hovered', async () => {
    render(<App sessionId="session-1" />);

    const scrollContainer = document.querySelector<HTMLElement>('[class*="chatMessageContainer"]');
    const messageActions = document.querySelector<HTMLElement>('[data-chat-message-actions="true"]');
    expect(scrollContainer).not.toBeNull();
    expect(messageActions).not.toBeNull();
    if (!scrollContainer || !messageActions) throw new Error('Expected chat scroll container and message actions');

    Object.defineProperty(scrollContainer, 'scrollHeight', { configurable: true, value: 1_000 });
    Object.defineProperty(scrollContainer, 'clientHeight', { configurable: true, value: 300 });
    fireEvent.scroll(scrollContainer);

    await waitFor(() => {
      expect(document.querySelector('[class*="overlayVertical"]')).not.toBeNull();
    });

    fireEvent.pointerMove(messageActions, { clientX: 20, clientY: 20 });

    await waitFor(() => {
      expect(document.querySelector('[class*="overlayVertical"]')).not.toBeNull();
    });
  });

  it('keeps fallback controls available when turn markers are not measured yet', () => {
    setupTurnMarkers(0);
    mocks.useChatController.mockReturnValue(createControllerState(true, {
      isAtTop: false,
      isAtBottom: true,
    }));

    render(<App sessionId="session-1" />);

    const controls = document.querySelector('[class*="chatScrollControls"]');
    const buttons = controls?.querySelectorAll('button') ?? [];
    expect(controls).not.toBeNull();
    expect(buttons).toHaveLength(2);
    expect(buttons[0].hasAttribute('disabled')).toBe(false);
    expect(buttons[1].hasAttribute('disabled')).toBe(true);
  });

  it('sticks to the streaming answer after clicking down', () => {
    setupTurnMarkers(0);
    mocks.useChatController.mockReturnValue(createControllerState(true, {
      isAtTop: false,
      isAtBottom: false,
    }, {
      isStreaming: true,
    }));

    render(<App sessionId="session-1" />);

    const controls = document.querySelector('[class*="chatScrollControls"]');
    const buttons = controls?.querySelectorAll('button') ?? [];
    fireEvent.click(buttons[1]);

    expect(mocks.scrollToBottom).toHaveBeenCalledWith('auto', { stickToBottom: true });
  });

  it('keeps controls hidden when the chat is not scrollable', () => {
    mocks.useChatController.mockReturnValue(createControllerState(false));

    render(<App sessionId="session-1" />);

    expect(document.querySelector('[class*="chatScrollControls"]')).toBeNull();
  });

  it('places the shared header above the sidebar slot and chat workspace', () => {
    render(
      <App
        sessionId="session-1"
        workspaceLeading={<aside data-testid="chat-sidebar-slot">Chat history</aside>}
      />
    );

    const chatContainer = document.querySelector<HTMLElement>('[class*="chatContainer"]');
    const header = screen.getByRole('banner');
    const workspace = document.querySelector<HTMLElement>('[data-chat-workspace="true"]');
    const sidebarSlot = screen.getByTestId('chat-sidebar-slot');
    const chatMain = document.querySelector<HTMLElement>('[data-chat-main="true"]');
    const messageViewport = document.querySelector<HTMLElement>('[class*="chatMessageContainer"]');

    expect(chatContainer).not.toBeNull();
    expect(workspace).not.toBeNull();
    expect(chatMain).not.toBeNull();
    expect(messageViewport).not.toBeNull();
    expect(header.getAttribute('data-app-page-header')).toBe('true');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(header.querySelector('[data-app-page-header-title="true"] h1')).toBeTruthy();
    expect(header.querySelector('[data-app-page-header-meta="true"]')).toBeTruthy();
    expect(header.querySelector('[data-app-page-header-actions="true"]')).toBeTruthy();
    expect(chatContainer?.firstElementChild).toBe(header);
    expect(header.nextElementSibling).toBe(workspace);
    expect(workspace?.firstElementChild).toBe(sidebarSlot);
    expect(workspace?.lastElementChild).toBe(chatMain);
    expect(chatMain?.contains(messageViewport)).toBe(true);
  });

  it('limits chat drag and drop handlers to the main workspace', () => {
    render(
      <App
        sessionId="session-1"
        workspaceLeading={<aside data-testid="chat-sidebar-slot">Chat history</aside>}
      />
    );

    const sidebarSlot = screen.getByTestId('chat-sidebar-slot');
    const chatMain = document.querySelector<HTMLElement>('[data-chat-main="true"]');
    expect(chatMain).not.toBeNull();
    if (!chatMain) throw new Error('Expected chat main workspace');

    fireEvent.dragEnter(sidebarSlot);
    fireEvent.drop(sidebarSlot);

    expect(mocks.handleDragEnter).not.toHaveBeenCalled();
    expect(mocks.handleDrop).not.toHaveBeenCalled();

    fireEvent.dragEnter(chatMain);
    fireEvent.drop(chatMain);

    expect(mocks.handleDragEnter).toHaveBeenCalledTimes(1);
    expect(mocks.handleDrop).toHaveBeenCalledTimes(1);
  });

  it('preserves the header action callbacks after the workspace layout refactor', () => {
    const onToggleChatSidebar = vi.fn();
    const onCreateChat = vi.fn();
    const onRenameChat = vi.fn();

    render(
      <App
        sessionId="session-1"
        chatTitle="Release readiness"
        isChatSidebarOpen={false}
        onToggleChatSidebar={onToggleChatSidebar}
        onCreateChat={onCreateChat}
        onRenameChat={onRenameChat}
        workspaceLeading={<aside>Chat history</aside>}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: 'Показать историю чатов' }));
    fireEvent.click(screen.getByRole('button', { name: 'Переключить чат на всю ширину' }));
    fireEvent.click(screen.getByRole('button', { name: 'Показать метрики генерации' }));
    fireEvent.click(screen.getByRole('button', { name: 'Создать новый чат' }));
    fireEvent.click(screen.getByRole('button', { name: 'Переименовать чат' }));

    const renameInput = screen.getByRole('textbox', { name: 'Новое имя' });
    fireEvent.change(renameInput, { target: { value: 'Release readiness updated' } });
    fireEvent.submit(renameInput.closest('form')!);

    expect(onToggleChatSidebar).toHaveBeenCalledTimes(1);
    expect(mocks.toggleContentLayout).toHaveBeenCalledTimes(1);
    expect(mocks.toggleGenerationMetrics).toHaveBeenCalledTimes(1);
    expect(onCreateChat).toHaveBeenCalledTimes(1);
    expect(onRenameChat).toHaveBeenCalledWith('Release readiness updated');
  });

  it('renders durable branch controls and switches to the selected branch', () => {
    const controllerState = createControllerState(false, {}, {
      branchOptions: [
        { assistantMessageId: 'assistant-1', active: false },
        { assistantMessageId: 'assistant-2', active: true },
        { assistantMessageId: 'assistant-3', active: false },
      ],
    });
    mocks.useChatController.mockReturnValue(controllerState);

    render(<App sessionId="session-1" />);

    expect(screen.getByLabelText('Навигация по веткам')).not.toBeNull();
    expect(screen.getByLabelText('Активная ветка').textContent).toContain('2 / 3');

    fireEvent.click(screen.getByRole('button', { name: 'Предыдущая ветка' }));
    expect(controllerState.actions.selectBranchOption).toHaveBeenCalledWith('assistant-1');

    fireEvent.click(screen.getByRole('button', { name: 'Следующая ветка' }));
    expect(controllerState.actions.selectBranchOption).toHaveBeenCalledWith('assistant-3');
  });

  it('uses fast-route duration instead of a zero-token chip when only duration is available', () => {
    mocks.useChatController.mockReturnValue(createControllerState(false, {}, {
      messages: [
        messages[0],
        {
          ...messages[1],
          generationStats: {
            model: 'fast-indexed-extractive',
            totalTokens: 0,
            durationMs: 8,
            tokensPerSecond: 0,
          },
        },
      ],
    }));

    render(<App sessionId="session-1" />);

    expect(screen.getByRole('button', { name: 'Показать детали метрик' }).textContent).toBe('8 ms');
    expect(screen.queryByText('0 токенов')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Показать детали метрик' }));

    expect(screen.getByText('Длительность')).toBeTruthy();
    expect(screen.getAllByText('8 ms').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('нет данных').length).toBeGreaterThanOrEqual(2);
    expect(screen.queryByText('0,00 ток/с')).toBeNull();
  });

});
