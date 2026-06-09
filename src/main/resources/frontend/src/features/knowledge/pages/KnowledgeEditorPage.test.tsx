import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type React from 'react';
import KnowledgeEditorPage from './KnowledgeEditorPage';

const editorMockState = vi.hoisted(() => ({
    page: null as null | { id: string; title: string; content: string; spaceId?: string | null },
    title: '',
    content: '',
}));

const routeTransitionMock = vi.hoisted(() => ({
    navigateWithTransition: vi.fn(),
}));

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        navigate: vi.fn(),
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
        onTitleChange,
    }: {
        initialContent?: string;
        onChange: (content: string) => void;
        showPageTitle?: boolean;
        pageTitle?: string;
        pageTitlePlaceholder?: string;
        canEditTitle?: boolean;
        onTitleChange?: (title: string) => void;
    }) => {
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
                onChange: (event: React.ChangeEvent<HTMLTextAreaElement>) => onChange(event.currentTarget.value),
            })
        );
    });

    return {
        KnowledgeEditor,
    };
});

vi.mock('../components/KnowledgeTreeSidebar', () => ({
    KnowledgeTreeSidebar: () => null,
}));

vi.mock('../components/KnowledgePageHeader', () => ({
    KnowledgePageHeader: () => <div data-testid="knowledge-page-header" />,
}));

vi.mock('../components/KnowledgeDecompositionConstructorPanel', async () => {
    const React = await import('react');

    return {
        KnowledgeDecompositionConstructorPanel: ({ isOpen }: { isOpen: boolean }) => (
            isOpen
                ? React.createElement('div', { role: 'dialog', 'aria-label': 'Декомпозиция' }, 'Модальное окно декомпозиции')
                : null
        ),
    };
});

vi.mock('../hooks/useKnowledgeTree', () => ({
    useKnowledgeTree: () => ({
        items: [],
        isLoading: false,
    }),
}));

vi.mock('../hooks/useFileUpload', () => ({
    useFileUpload: () => ({
        uploads: [],
        uploadFilesAsync: vi.fn(),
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
        useKnowledgeEditor: () => {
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
                itemType: 'page' as const,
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
        routeTransitionMock.navigateWithTransition.mockClear();
    });

    it('does not show the page title block in edit mode', () => {
        editorMockState.title = 'Static edit title';

        renderPage(<KnowledgeEditorPage pageId="page-1" itemType="page" />);

        expect(screen.queryByRole('heading', { level: 1, name: 'Static edit title' })).toBeNull();
        expect(screen.getAllByRole('textbox')).toHaveLength(1);
        expect(screen.getByTestId('knowledge-editor')).toBeTruthy();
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

        renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        expect(screen.queryByTestId('knowledge-page-header')).toBeNull();
        const title = screen.getByRole('heading', { level: 1, name: 'Header page title' });
        expect(title).toBeTruthy();
        expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
        expect(screen.queryByRole('button', { name: 'Конструктор' })).toBeNull();
        expect(screen.getByRole('button', { name: 'Артефактный агент' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Декомпозировать' })).toBeTruthy();
    });

    it('keeps the knowledge page header in edit mode', () => {
        renderPage(<KnowledgeEditorPage pageId="page-1" itemType="page" />);

        expect(screen.getByTestId('knowledge-page-header')).toBeTruthy();
    });

    it('opens the decomposition modal from the combined action', async () => {
        const user = userEvent.setup();
        editorMockState.title = 'Header page title';

        renderPage(<KnowledgeEditorPage pageId="page-1" readOnly />);

        await user.click(screen.getByRole('button', { name: 'Декомпозировать' }));

        expect(screen.getByRole('dialog', { name: 'Декомпозиция' })).toBeTruthy();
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

    it('returns from page editing to the page view', async () => {
        const user = userEvent.setup();

        renderPage(<KnowledgeEditorPage pageId="page-1" itemType="page" />);

        const [backButton] = screen.getAllByRole('button');
        await user.click(backButton);

        expect(routeTransitionMock.navigateWithTransition).toHaveBeenCalledWith('/knowledge/page-1');
    });
});
