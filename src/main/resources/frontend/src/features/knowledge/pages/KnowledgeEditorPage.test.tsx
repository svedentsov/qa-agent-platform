import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import KnowledgeEditorPage from './KnowledgeEditorPage';

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        navigate: vi.fn(),
    }),
}));

vi.mock('../components/editor', async () => {
    const React = await import('react');
    const KnowledgeEditor = React.memo(({ onChange }: { onChange: (content: string) => void }) => {
        const editorRef = React.useRef<HTMLTextAreaElement>(null);

        React.useEffect(() => {
            editorRef.current?.focus();
        });

        return React.createElement('textarea', {
            ref: editorRef,
            'aria-label': 'Редактор',
            onChange: (event: React.ChangeEvent<HTMLTextAreaElement>) => onChange(event.currentTarget.value),
        });
    });

    return {
        KnowledgeEditor,
    };
});

vi.mock('../components/CollectionListSidebar', () => ({
    CollectionListSidebar: () => null,
}));

vi.mock('../store/useKnowledgeStore', () => ({
    useKnowledgeStore: (selector: (state: unknown) => unknown) =>
        selector({
            selectedCollectionId: null,
            setSelectedCollectionId: () => undefined,
            isCollectionPanelOpen: false,
            setIsCollectionPanelOpen: () => undefined,
            setCollectionPanelMode: () => undefined,
            setEditingCollectionId: () => undefined,
        }),
}));

vi.mock('../hooks/useKnowledgeEditor', async () => {
    const React = await import('react');

    return {
        useKnowledgeEditor: () => {
            const [title, setTitle] = React.useState('');
            const [content, setContent] = React.useState('');

            return {
                page: null,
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

describe('KnowledgeEditorPage title input', () => {
    afterEach(cleanup);

    it('keeps caret position when typing title characters in the middle', async () => {
        const user = userEvent.setup();

        render(<KnowledgeEditorPage itemType="page" />);

        const titleInput = screen.getByPlaceholderText('Название страницы') as HTMLInputElement;

        await user.type(titleInput, 'abcdef');
        titleInput.setSelectionRange(3, 3);

        await user.keyboard('1');
        expect(titleInput.value).toBe('abc1def');
        expect(titleInput.selectionStart).toBe(4);

        await user.keyboard('2');
        expect(titleInput.value).toBe('abc12def');
        expect(titleInput.selectionStart).toBe(5);
    });

    it('does not let the editor steal focus after a title change', async () => {
        const user = userEvent.setup();

        render(<KnowledgeEditorPage itemType="page" />);

        const titleInput = screen.getByRole('textbox', { name: 'Название страницы' }) as HTMLInputElement;

        await user.click(titleInput);
        await user.type(titleInput, 'a');

        expect(document.activeElement).toBe(titleInput);
    });
});
