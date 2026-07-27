import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type React from 'react';
import KnowledgeEditorPage from './KnowledgeEditorPage';

const editorMockState = vi.hoisted(() => ({
    page: null as null | {
        id: string;
        title: string;
        content: string;
        spaceId?: string | null;
        editable?: boolean;
        shareManageable?: boolean;
    },
    title: '',
    content: '',
    hasLoadFailure: false,
    renderCount: 0,
}));

const treeMockState = vi.hoisted(() => ({
    items: [] as Array<{
        id: string;
        type: 'page' | 'file' | 'folder';
        title: string;
        fileName?: string;
    }>,
}));

const routeTransitionMock = vi.hoisted(() => ({
    navigateWithTransition: vi.fn(),
}));

const routerMockState = vi.hoisted(() => ({
    search: '',
}));

const apiMock = vi.hoisted(() => ({
    getKnowledgePageGrants: vi.fn().mockResolvedValue([]),
    grantKnowledgePageRead: vi.fn(),
    revokeKnowledgePageRead: vi.fn(),
    transferKnowledgePageOwnership: vi.fn(),
}));

vi.mock('../../../api', () => ({
    api: apiMock,
}));

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        navigate: vi.fn(),
        search: routerMockState.search,
    }),
}));

vi.mock('../hooks/useKnowledgeRouteTransition', () => ({
    useKnowledgeRouteTransition: () => routeTransitionMock,
}));

vi.mock('../components/editor', async () => {
    const React = await import('react');
    const KnowledgeEditor = React.memo(({
        initialContent,
        onChange,
        showPageTitle = true,
        pageTitle,
        pageTitlePlaceholder,
        canEditTitle,
        editable = true,
        onTitleChange,
    }: {
        initialContent?: string;
        onChange: (content: string) => void;
        showPageTitle?: boolean;
        pageTitle?: string;
        pageTitlePlaceholder?: string;
        canEditTitle?: boolean;
        editable?: boolean;
        onTitleChange?: (title: string) => void;
    }) => {
        editorMockState.renderCount += 1;
        const editorRef = React.useRef<HTMLTextAreaElement>(null);

        React.useEffect(() => {
            if (
                document.activeElement instanceof HTMLInputElement &&
                document.activeElement.getAttribute('aria-label') === pageTitlePlaceholder
            ) {
                return;
            }

            editorRef.current?.focus();
        }, [pageTitlePlaceholder]);

        return React.createElement(
            React.Fragment,
            null,
            showPageTitle && (canEditTitle
                ? React.createElement('input', {
                    defaultValue: pageTitle,
                    placeholder: pageTitlePlaceholder,
                    'aria-label': pageTitlePlaceholder,
                    onChange: (event: React.ChangeEvent<HTMLInputElement>) => onTitleChange?.(event.currentTarget.value),
                })
                : React.createElement('h1', {}, pageTitle || pageTitlePlaceholder)),
            React.createElement('textarea', {
                ref: editorRef,
                'data-testid': 'knowledge-editor',
                defaultValue: initialContent,
                'aria-label': 'Редактор',
                readOnly: !editable,
                onChange: (event: React.ChangeEvent<HTMLTextAreaElement>) => onChange(event.currentTarget.value),
            })
        );
    });

    return {
        KnowledgeEditor,
    };
});

vi.mock('../components/KnowledgeTreeSidebar', () => ({
    KnowledgeTreeSidebar: ({ showEditActions }: { showEditActions?: boolean }) => (
        <div data-testid="knowledge-tree-sidebar" data-show-edit-actions={String(showEditActions)} />
    ),
}));

vi.mock('../components/KnowledgeTraceabilityPanel', () => ({
    KnowledgeTraceabilityPanel: ({ knowledgePageId }: { knowledgePageId: string }) => (
        <div data-testid="knowledge-traceability-panel" data-knowledge-page-id={knowledgePageId} />
    ),
}));

vi.mock('../hooks/useKnowledgeTree', () => ({
    useKnowledgeTree: () => ({
        items: treeMockState.items,
        isLoading: false,
    }),
}));

vi.mock('../store/useKnowledgeStore', () => ({
    useKnowledgeStore: (selector: (state: unknown) => unknown) =>
        selector({
            selectedSpaceId: null,
            setSelectedSpaceId: () => undefined,
            itemSearchTerm: '',
            setItemSearchTerm: () => undefined,
            isDragging: false,
            setIsDragging: () => undefined,
        }),
}));

vi.mock('../hooks/useKnowledgeEditor', async () => {
    const React = await import('react');

    return {
        useKnowledgeEditor: ({ itemType = 'page' }: { itemType?: 'page' | 'file' }) => {
            const [title, setTitle] = React.useState(editorMockState.title);
            const [content, setContent] = React.useState(editorMockState.content);

            return {
                page: editorMockState.page,
                content,
                title,
                isLoading: false,
                isSaving: false,
                isDirty: title !== '' || content !== '',
                error: null,
                hasLoadFailure: editorMockState.hasLoadFailure,
                itemType,
                setTitle,
                setContent,
                save: vi.fn().mockResolvedValue(undefined),
                create: vi.fn().mockResolvedValue(null),
                reset: vi.fn(),
            };
        },
    };
});

const renderPage = (component: React.ReactElement) => {
    const queryClient = new QueryClient({
        defaultOptions: {
            queries: { retry: false },
            mutations: { retry: false },
        },
    });

    return render(
        <QueryClientProvider client={queryClient}>
            {component}
        </QueryClientProvider>
    );
};

describe('KnowledgeEditorPage', () => {
    afterEach(() => {
        cleanup();
        editorMockState.page = null;
        editorMockState.title = '';
        editorMockState.content = '';
        editorMockState.hasLoadFailure = false;
        editorMockState.renderCount = 0;
        treeMockState.items = [];
        routerMockState.search = '';
        routeTransitionMock.navigateWithTransition.mockClear();
        apiMock.getKnowledgePageGrants.mockReset().mockResolvedValue([]);
        apiMock.grantKnowledgePageRead.mockReset();
        apiMock.revokeKnowledgePageRead.mockReset();
        apiMock.transferKnowledgePageOwnership.mockReset();
    });

    it('shows an editable document header title in edit mode', async () => {
        const user = userEvent.setup();
        editorMockState.title = 'Static edit title';

        const { container } = renderPage(<KnowledgeEditorPage pageId="page-1" itemType="page" />);

        const titleInput = screen.getByRole('textbox', { name: 'Название страницы' }) as HTMLInputElement;
        const shell = container.querySelector<HTMLElement>('[data-sidebar-layout-shell="true"]');
        const header = container.querySelector<HTMLElement>('[data-app-page-header="true"]');
        const workspace = container.querySelector<HTMLElement>('[data-sidebar-layout-workspace="true"]');
        const sidebar = screen.getByTestId('knowledge-tree-sidebar');
        const content = container.querySelector<HTMLElement>('[data-sidebar-layout-content="true"]');
        const actions = header?.querySelector<HTMLElement>('[data-app-page-header-actions="true"]');

        expect(titleInput.value).toBe('Static edit title');
        expect(titleInput.getAttribute('data-app-page-header-title')).toBe('true');
        expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
        expect(shell?.firstElementChild).toBe(header);
        expect(header?.nextElementSibling).toBe(workspace);
        expect(workspace?.firstElementChild).toBe(sidebar);
        expect(sidebar.nextElementSibling).toBe(content);
        expect(actions?.contains(screen.getByRole('button', { name: 'Назад' }))).toBe(true);
        expect(actions?.contains(screen.getByRole('button', { name: 'Сохранить' }))).toBe(true);
        expect(screen.getByRole('button', { name: 'Назад' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Сохранить' })).toBeTruthy();
        expect(screen.queryByTestId('knowledge-page-header')).toBeNull();
        expect(screen.queryByRole('heading', { level: 1, name: 'Static edit title' })).toBeNull();
        expect(screen.getAllByRole('textbox')).toHaveLength(2);
        expect(screen.getByTestId('knowledge-editor')).toBeTruthy();
        const editorRenderCountAfterMount = editorMockState.renderCount;

        await user.clear(titleInput);
        await user.type(titleInput, 'Updated edit title');

        expect(titleInput.value).toBe('Updated edit title');
        expect(editorMockState.renderCount).toBe(editorRenderCountAfterMount);
    });

    it('shows an existing empty page as empty content', () => {
        editorMockState.page = {
            id: 'empty-page',
            title: 'empty page',
            content: '',
            spaceId: 'space-1',
        };
        editorMockState.title = 'empty page';
        editorMockState.content = 'previous page content';

        renderPage(<KnowledgeEditorPage pageId="empty-page" readOnly />);

        const editor = screen.getByTestId('knowledge-editor') as HTMLTextAreaElement;
        expect(editor.value).toBe('');
        expect(screen.getByTestId('knowledge-traceability-panel').getAttribute('data-knowledge-page-id'))
            .toBe('empty-page');
    });

    it('does not render traceability for an unsaved page or a file', () => {
        const { unmount } = renderPage(<KnowledgeEditorPage />);
        expect(screen.queryByTestId('knowledge-traceability-panel')).toBeNull();
        unmount();

        renderPage(<KnowledgeEditorPage fileId="file-123" itemType="file" readOnly />);
        expect(screen.queryByTestId('knowledge-traceability-panel')).toBeNull();
    });

    it('fails closed without stale editor controls when an existing page cannot be loaded', () => {
        editorMockState.page = {
            id: 'private-page',
            title: 'Stale private title',
            content: 'STALE_PRIVATE_TOKEN',
        };
        editorMockState.title = 'Stale private title';
        editorMockState.content = 'STALE_PRIVATE_TOKEN';
        editorMockState.hasLoadFailure = true;

        renderPage(<KnowledgeEditorPage pageId="private-page" readOnly />);

        expect(screen.getByRole('alert').textContent).toContain('Страница недоступна');
        expect(screen.queryByTestId('knowledge-editor')).toBeNull();
        expect(screen.queryByRole('button', { name: 'Редактировать' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Сохранить' })).toBeNull();
        expect(screen.queryByText('STALE_PRIVATE_TOKEN')).toBeNull();
    });

    it('opens a new page with empty content even if previous page state is still present', () => {
        editorMockState.page = {
            id: 'page-1',
            title: 'Previous page',
            content: 'Previous page content',
            spaceId: 'space-1',
        };
        editorMockState.title = 'Previous page';
        editorMockState.content = 'Previous page content';

        renderPage(<KnowledgeEditorPage />);

        const editor = screen.getByTestId('knowledge-editor') as HTMLTextAreaElement;
        expect(editor.value).toBe('');
    });

    it('shows the page title and edit action in view mode', () => {
        editorMockState.title = 'Header page title';

        const { container } = renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        expect(screen.queryByTestId('knowledge-page-header')).toBeNull();
        const title = screen.getByRole('heading', { level: 1, name: 'Header page title' });
        expect(title).toBeTruthy();
        expect(title.getAttribute('data-app-page-header-title')).toBe('true');
        expect(title.closest('[data-app-page-header="true"]')?.getAttribute('data-page-header-layout'))
            .toBe('compact');
        expect(container.querySelector('[data-app-page-header-leading="true"]')?.contains(title)).toBe(true);
        expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    });

    it('starts page content editing from view mode', async () => {
        const user = userEvent.setup();
        editorMockState.title = 'Header page title';

        renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        const buttons = screen.getAllByRole('button');
        const editButton = buttons[buttons.length - 1];
        await user.click(editButton);

        expect(routeTransitionMock.navigateWithTransition).toHaveBeenCalledWith('/knowledge/page-1/edit');
    });

    it('does not expose mutation controls in an attachment view', () => {
        editorMockState.title = 'Attached source';
        routerMockState.search = '?view=attachment';

        renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        expect(screen.queryByRole('button', { name: 'Редактировать' })).toBeNull();
        expect(screen.getByTestId('knowledge-tree-sidebar').getAttribute('data-show-edit-actions')).toBe('false');
        expect(screen.getByRole('button', { name: 'Назад' })).toBeTruthy();
    });

    it('uses authoritative file metadata and content while keeping an attachment view read-only', () => {
        editorMockState.title = 'Файл';
        editorMockState.content = 'AUTHORITATIVE_FILE_CONTENT';
        treeMockState.items = [{
            id: 'file-123',
            type: 'file',
            title: 'authoritative-name.txt',
            fileName: 'authoritative-name.txt',
        }];
        routerMockState.search = '?view=attachment';

        renderPage(<KnowledgeEditorPage fileId="file-123" itemType="file" readOnly />);

        expect(screen.getByRole('heading', { level: 1, name: 'authoritative-name.txt' })).toBeTruthy();
        const editor = screen.getByTestId('knowledge-editor') as HTMLTextAreaElement;
        expect(editor.value).toBe('AUTHORITATIVE_FILE_CONTENT');
        expect(editor.readOnly).toBe(true);
        expect(screen.queryByRole('button', { name: 'Редактировать' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Сохранить' })).toBeNull();
        expect(screen.getByTestId('knowledge-tree-sidebar').getAttribute('data-show-edit-actions')).toBe('false');
    });

    it('returns from page editing to the page view', async () => {
        const user = userEvent.setup();

        renderPage(<KnowledgeEditorPage pageId="page-1" itemType="page" />);

        const backButton = screen.getByRole('button', { name: 'Назад' });
        await user.click(backButton);

        expect(routeTransitionMock.navigateWithTransition).toHaveBeenCalledWith('/knowledge/page-1');
    });

    it('requires an explicit second confirmation before transferring ownership', async () => {
        const user = userEvent.setup();
        editorMockState.page = {
            id: 'page-1',
            title: 'Owned source',
            content: 'Source content',
            editable: true,
            shareManageable: true,
        };
        editorMockState.title = 'Owned source';
        apiMock.transferKnowledgePageOwnership.mockResolvedValue({
            ownerUserId: 'target-id',
            username: 'target@example.test',
            displayName: 'Target',
            transferredAt: '2026-07-20T12:45:00Z',
        });

        renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        await user.click(screen.getByRole('button', { name: 'Поделиться' }));
        const targetInput = screen.getByRole('textbox', { name: 'Новый владелец' });
        await user.type(targetInput, 'target@example.test');
        await user.click(screen.getByRole('button', { name: 'Продолжить' }));

        expect(apiMock.transferKnowledgePageOwnership).not.toHaveBeenCalled();
        expect(screen.getByRole('group', { name: 'Подтверждение передачи владения' }).textContent)
            .toContain('target@example.test');

        await user.click(screen.getByRole('button', { name: 'Подтвердить передачу' }));

        expect(apiMock.transferKnowledgePageOwnership)
            .toHaveBeenCalledWith('page-1', 'target@example.test');
        expect(routeTransitionMock.navigateWithTransition).toHaveBeenCalledWith('/knowledge');
    });
});
