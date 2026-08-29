import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, createEvent, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { useState } from 'react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { ChatInput } from './ChatInput';
import { RouterProvider, useRouter } from '@/hooks/useRouter';
import { UserPrompt } from '@/features/prompts/types';
import { CUSTOM_AGENTS_STORAGE_KEY } from '@/features/agents/customAgents';

class ResizeObserverMock {
    observe() {}
    unobserve() {}
    disconnect() {}
}

const apiMocks = vi.hoisted(() => ({
    getAgents: vi.fn(),
    getFiles: vi.fn(),
    getKnowledgePages: vi.fn(),
    getModels: vi.fn(),
}));

vi.mock('@/api', () => ({
    api: apiMocks,
}));

const promptApiMocks = vi.hoisted(() => ({
    getAllPrompts: vi.fn(),
    incrementUsage: vi.fn(),
    renderPrompt: vi.fn(),
}));

vi.mock('@/features/prompts/api/promptApi', () => promptApiMocks);

const makePrompt = (overrides: Partial<UserPrompt> = {}): UserPrompt => ({
    id: 'prompt-1',
    userId: '__system__',
    name: 'Аудит критериев приемки',
    description: 'Проверяет критерии приемки на полноту и тестируемость.',
    categoryName: 'Качество',
    content: 'Проверь критерии {{criteria}}',
    variables: [{ name: 'criteria', type: 'STRING', required: true }],
    usageCount: 0,
    isSystemTemplate: true,
    createdAt: '2026-04-26T10:00:00Z',
    updatedAt: '2026-04-26T10:00:00Z',
    ...overrides,
});

const renderInput = (
    props: Partial<React.ComponentProps<typeof ChatInput>> = {},
    files: Array<{
        id: string;
        fileName: string;
        source?: {
            sourceId: string;
            versionId: string;
            contentHash: string;
            status: string;
        } | null;
        sourceVersionNumber?: number | null;
    }> = [],
    pageMeta: { totalPages?: number; totalElements?: number; number?: number; size?: number } = {},
) => {
    const queryClient = new QueryClient({
        defaultOptions: {
            queries: {
                retry: false,
            },
        },
    });
    queryClient.setQueryData(['files', 0, 20, { id: 'createdAt', desc: true }, ''], {
        content: files,
        totalPages: pageMeta.totalPages ?? 1,
        totalElements: pageMeta.totalElements ?? files.length,
        number: pageMeta.number ?? 0,
        size: pageMeta.size ?? 20,
    });

    return render(
        <QueryClientProvider client={queryClient}>
            <RouterProvider>
                <ChatInput
                    onSendMessage={vi.fn()}
                    onStopGenerating={vi.fn()}
                    onRequestRuntimeStatus={vi.fn()}
                    onSteerRuntime={vi.fn()}
                    onApproveRuntime={vi.fn()}
                    onRejectRuntime={vi.fn()}
                    onCancelRuntime={vi.fn()}
                    onResumeRuntime={vi.fn()}
                    onUpload={vi.fn()}
                    uploadFailures={[]}
                    onRetryUpload={vi.fn()}
                    onDismissUpload={vi.fn()}
                    onToggleFileSelection={vi.fn()}
                    isLoading={false}
                    isUploading={false}
                    selectedFileIds={new Set()}
                    onClearSelection={vi.fn()}
                    layoutMode="full"
                    {...props}
                />
            </RouterProvider>
        </QueryClientProvider>
    );
};

const renderKeyedInput = (
    props: Partial<React.ComponentProps<typeof ChatInput>> = {}
) => {
    const queryClient = new QueryClient({
        defaultOptions: {
            queries: {
                retry: false,
            },
        },
    });

    const KeyedChatInput = () => {
        const { pathname, search } = useRouter();
        return (
            <ChatInput
                key={`${pathname}${search}`}
                onSendMessage={vi.fn()}
                onStopGenerating={vi.fn()}
                onRequestRuntimeStatus={vi.fn()}
                onSteerRuntime={vi.fn()}
                onApproveRuntime={vi.fn()}
                onRejectRuntime={vi.fn()}
                onCancelRuntime={vi.fn()}
                onResumeRuntime={vi.fn()}
                onUpload={vi.fn()}
                uploadFailures={[]}
                onRetryUpload={vi.fn()}
                onDismissUpload={vi.fn()}
                onToggleFileSelection={vi.fn()}
                isLoading={false}
                isUploading={false}
                selectedFileIds={new Set()}
                onClearSelection={vi.fn()}
                layoutMode="full"
                {...props}
            />
        );
    };

    return render(
        <QueryClientProvider client={queryClient}>
            <RouterProvider>
                <KeyedChatInput />
            </RouterProvider>
        </QueryClientProvider>
    );
};

const setEditorText = (editor: HTMLElement, text: string) => {
    Object.defineProperty(editor, 'innerText', {
        configurable: true,
        get: () => text,
    });
    fireEvent.input(editor);
};

const defineElementMetric = (element: HTMLElement, property: string, value: number) => {
    Object.defineProperty(element, property, {
        configurable: true,
        value,
    });
};

const pasteIntoEditor = (
    editor: HTMLElement,
    options: {
        text?: string;
        html?: string;
        files?: File[];
    }
) => {
    const event = new Event('paste', { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'clipboardData', {
        value: {
            files: options.files ?? [],
            getData: (type: string) => {
                if (type === 'text/plain') return options.text ?? '';
                if (type === 'text/html') return options.html ?? '';
                return '';
            },
        },
    });
    fireEvent(editor, event);
    return event;
};

const placeCaretAtEnd = (element: HTMLElement) => {
    const range = document.createRange();
    range.selectNodeContents(element);
    range.collapse(false);
    const selection = window.getSelection();
    selection?.removeAllRanges();
    selection?.addRange(range);
};

const insertTextAtCaret = (element: HTMLElement, text: string) => {
    const selection = window.getSelection();
    if (!selection?.rangeCount) {
        placeCaretAtEnd(element);
    }

    const range = window.getSelection()?.getRangeAt(0);
    if (!range) return;

    const node = document.createTextNode(text);
    range.insertNode(node);
    range.setStartAfter(node);
    range.collapse(true);
    selection?.removeAllRanges();
    selection?.addRange(range);
    fireEvent.input(element);
};

describe('ChatInput', () => {
    const originalResizeObserver = globalThis.ResizeObserver;

    beforeAll(() => {
        globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    });

    beforeEach(() => {
        apiMocks.getAgents.mockResolvedValue([]);
        apiMocks.getFiles.mockResolvedValue({ content: [] });
        apiMocks.getKnowledgePages.mockResolvedValue([]);
        apiMocks.getModels.mockResolvedValue([]);
        promptApiMocks.getAllPrompts.mockResolvedValue([]);
        promptApiMocks.incrementUsage.mockResolvedValue(undefined);
        promptApiMocks.renderPrompt.mockResolvedValue('Готовый текст промпта');
    });

    afterEach(() => {
        cleanup();
        window.localStorage.clear();
        window.history.replaceState(null, '', '/');
        vi.clearAllMocks();
    });

    afterAll(() => {
        globalThis.ResizeObserver = originalResizeObserver;
    });

    it('exposes accessible toolbar actions for prompt workflows', () => {
        renderInput();

        expect(screen.getByRole('button', { name: 'Переключить режим: сейчас агент' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Прикрепить файл' })).toBeTruthy();
        expect(screen.getByTestId('chat-composer')).toBeTruthy();
        expect(screen.getByTestId('chat-mode-agent').getAttribute('aria-pressed')).toBe('true');
        expect(screen.getByTestId('chat-upload')).toBeTruthy();
        expect(screen.getByTestId('chat-upload-input')).toBeTruthy();
        expect(screen.getByRole('button', { name: /Выбрать модель/ })).toBeTruthy();
        expect(screen.queryByRole('button', { name: 'Упомянуть источник знаний' })).toBeNull();
        expect(screen.getByRole('button', { name: 'Выбрать загруженный файл' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Вставить промпт' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Отправить запрос' })).toBeTruthy();
    });

    it('keeps a file-level upload failure visible with retry and dismiss actions', () => {
        const onRetryUpload = vi.fn();
        const onDismissUpload = vi.fn();
        renderInput({
            uploadFailures: [{
                id: 'failed-upload-1',
                fileName: 'unsupported.exe',
                error: 'Тип файла не поддерживается',
            }],
            onRetryUpload,
            onDismissUpload,
        });

        expect(screen.getByRole('alert').textContent)
            .toContain('unsupported.exe');
        expect(screen.getByRole('alert').textContent)
            .toContain('Тип файла не поддерживается');

        fireEvent.click(screen.getByRole('button', {
            name: 'Повторить загрузку файла unsupported.exe',
        }));
        fireEvent.click(screen.getByRole('button', {
            name: 'Убрать ошибку загрузки файла unsupported.exe',
        }));

        expect(onRetryUpload).toHaveBeenCalledWith('failed-upload-1');
        expect(onDismissUpload).toHaveBeenCalledWith('failed-upload-1');
    });

    it('uses a Russian Copilot-style placeholder for the composer', () => {
        renderInput();

        const editor = screen.getByRole('textbox', { name: 'Спросите что угодно или введите @, чтобы добавить контекст' });

        expect(editor.getAttribute('data-placeholder')).toBe('Спросите что угодно или введите @, чтобы добавить контекст');
    });

    it('places the model selector directly before the send button', () => {
        renderInput();

        const toolbarButtons = screen.getAllByRole('button');
        const modelButton = screen.getByRole('button', { name: /Выбрать модель/ });
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' });

        expect(toolbarButtons.indexOf(sendButton)).toBe(toolbarButtons.indexOf(modelButton) + 1);
    });

    it('moves keyboard focus from the editor to the toolbar on Tab', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const modeButton = screen.getAllByRole('button')[0];
        const agentButton = screen.getAllByRole('button')[1];

        editor.focus();
        fireEvent.keyDown(editor, { key: 'Tab' });

        expect(document.activeElement).toBe(modeButton);

        fireEvent.keyDown(modeButton, { key: 'Tab' });

        expect(document.activeElement).toBe(agentButton);
    });

    it('traverses the complete toolbar with Tab and Shift+Tab before submitting with Enter', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Keyboard end-to-end');
        const controls = [
            screen.getByRole('button', { name: 'Переключить режим: сейчас агент' }),
            screen.getByRole('button', { name: 'Вызвать агента' }),
            screen.getByRole('button', { name: 'Вставить промпт' }),
            screen.getByRole('button', { name: 'Прикрепить файл' }),
            screen.getByRole('button', { name: 'Выбрать загруженный файл' }),
            screen.getByRole('button', { name: /Выбрать модель/ }),
            screen.getByRole('button', { name: 'Отправить запрос' }),
        ];

        editor.focus();
        let currentControl = editor;
        for (const nextControl of controls) {
            fireEvent.keyDown(currentControl, { key: 'Tab' });
            expect(document.activeElement).toBe(nextControl);
            currentControl = nextControl;
        }

        for (let index = controls.length - 1; index > 0; index -= 1) {
            fireEvent.keyDown(controls[index], { key: 'Tab', shiftKey: true });
            expect(document.activeElement).toBe(controls[index - 1]);
        }
        fireEvent.keyDown(controls[0], { key: 'Tab', shiftKey: true });
        expect(document.activeElement).toBe(editor);

        currentControl = editor;
        for (const nextControl of controls) {
            fireEvent.keyDown(currentControl, { key: 'Tab' });
            currentControl = nextControl;
        }
        fireEvent.keyDown(controls[controls.length - 1], { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith(
            'Keyboard end-to-end',
            undefined,
            undefined,
            [],
            undefined,
            'AGENT',
            []
        );
    });

    it('activates primary toolbar actions from the keyboard', () => {
        renderInput();

        const buttons = screen.getAllByRole('button');
        const modeButton = buttons[0];
        const agentButton = buttons[1];

        fireEvent.keyDown(modeButton, { key: 'Enter' });
        expect(modeButton.getAttribute('aria-pressed')).toBe('false');

        fireEvent.keyDown(agentButton, { key: 'Enter' });
        expect(agentButton.getAttribute('aria-expanded')).toBe('true');
    });

    it('submits the message when the send button is activated from the keyboard', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Keyboard submit');
        const buttons = screen.getAllByRole('button');
        const sendButton = buttons[buttons.length - 1];

        fireEvent.keyDown(sendButton, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith('Keyboard submit', undefined, undefined, [], undefined, 'AGENT', []);
    });

    it('renders the model selector as text without a chevron icon', () => {
        renderInput();

        const modelButton = screen.getByRole('button', { name: /Выбрать модель/ });

        expect(modelButton.querySelector('svg')).toBeNull();
        expect(modelButton.textContent).toContain('Авто');
    });

    it('places attach file immediately after prompt insertion with a plus icon', () => {
        renderInput();

        const toolbarButtons = screen.getAllByRole('button');
        const promptButton = screen.getByRole('button', { name: 'Вставить промпт' });
        const attachButton = screen.getByRole('button', { name: 'Прикрепить файл' });
        const attachIcon = attachButton.querySelector('svg');

        expect(toolbarButtons.indexOf(attachButton)).toBe(toolbarButtons.indexOf(promptButton) + 1);
        expect(attachIcon?.classList.contains('lucide-plus')).toBe(true);
    });

    it('selects an existing uploaded file from the visible file picker', async () => {
        const onToggleFileSelection = vi.fn();
        renderInput(
            { onToggleFileSelection },
            [{ id: 'file-1', fileName: 'requirements.md' }]
        );

        fireEvent.click(screen.getByRole('button', { name: 'Выбрать загруженный файл' }));
        const fileOption = await screen.findByRole('menuitemcheckbox', { name: /requirements\.md/ });

        expect(fileOption.getAttribute('aria-checked')).toBe('false');
        fireEvent.click(fileOption);

        expect(onToggleFileSelection).toHaveBeenCalledWith('file-1');
    });

    it('searches and paginates server-side instead of truncating the picker to twenty files', async () => {
        apiMocks.getFiles.mockImplementation(async (request: { page: number; query: string }) => {
            if (request.query === 'oldest') {
                return {
                    content: [{ id: 'file-oldest', fileName: 'oldest-requirements.md' }],
                    totalPages: 1,
                    totalElements: 1,
                    number: 0,
                    size: 20,
                };
            }
            return {
                content: [{ id: 'file-page-2', fileName: 'page-two.md' }],
                totalPages: 2,
                totalElements: 21,
                number: request.page,
                size: 20,
            };
        });
        renderInput(
            {},
            [{ id: 'file-page-1', fileName: 'page-one.md' }],
            { totalPages: 2, totalElements: 21 },
        );

        fireEvent.click(screen.getByTestId('chat-source-picker'));
        expect(await screen.findByText('Страница 1 из 2')).toBeTruthy();
        fireEvent.click(screen.getByRole('button', { name: 'Следующая страница файлов' }));
        expect(await screen.findByText('page-two.md')).toBeTruthy();
        await waitFor(() => expect(apiMocks.getFiles).toHaveBeenCalledWith(expect.objectContaining({ page: 1, query: '' })));

        fireEvent.change(screen.getByTestId('chat-source-search'), { target: { value: 'oldest' } });
        expect(await screen.findByText('oldest-requirements.md')).toBeTruthy();
        await waitFor(() => expect(apiMocks.getFiles).toHaveBeenCalledWith(expect.objectContaining({ page: 0, query: 'oldest' })));
    });

    it('exposes immutable source readiness and lineage in picker and context pill', async () => {
        const source = {
            sourceId: 'source-1',
            versionId: 'version-7',
            contentHash: 'a'.repeat(64),
            status: 'READY',
        };
        renderInput(
            { selectedFileIds: new Set(['file-1']) },
            [{
                id: 'file-1',
                fileName: 'requirements.md',
                source,
                sourceVersionNumber: 7,
            }]
        );

        const pill = screen.getByTestId('chat-source-pill-file-1');
        expect(pill.getAttribute('data-source-id')).toBe('source-1');
        expect(pill.getAttribute('data-source-version-id')).toBe('version-7');
        expect(pill.getAttribute('data-source-content-hash')).toBe('a'.repeat(64));
        expect(pill.getAttribute('data-source-status')).toBe('READY');
        expect(pill.getAttribute('data-version-id')).toBe('version-7');
        expect(pill.getAttribute('data-content-hash')).toBe('a'.repeat(64));
        expect(pill.getAttribute('data-status')).toBe('READY');
        expect(pill.textContent).toContain('READY · v7');

        fireEvent.click(screen.getByTestId('chat-source-picker'));
        const option = await screen.findByTestId('chat-source-option-file-1');
        expect(option.getAttribute('data-version-id')).toBe('version-7');
        expect(option.getAttribute('data-content-hash')).toBe('a'.repeat(64));
        expect(option.getAttribute('data-status')).toBe('READY');
        expect(option.getAttribute('data-source-status')).toBe('READY');
        expect(option.textContent).toContain('READY · v7');
    });

    it('refreshes an uploaded source until the backend reports READY', async () => {
        const uploadedSource = {
            sourceId: 'source-lifecycle',
            versionId: 'version-lifecycle',
            contentHash: 'b'.repeat(64),
            status: 'UPLOADED',
        };
        apiMocks.getFiles.mockResolvedValue({
            content: [{
                id: 'file-lifecycle',
                fileName: 'lifecycle.txt',
                source: { ...uploadedSource, status: 'READY' },
                sourceVersionNumber: 1,
            }],
            totalPages: 1,
            totalElements: 1,
            number: 0,
            size: 20,
        });

        renderInput(
            { selectedFileIds: new Set(['file-lifecycle']) },
            [{
                id: 'file-lifecycle',
                fileName: 'lifecycle.txt',
                source: uploadedSource,
                sourceVersionNumber: 1,
            }]
        );

        expect(screen.getByTestId('chat-source-pill-file-lifecycle').textContent)
            .toContain('UPLOADED · v1');
        await waitFor(() => {
            expect(screen.getByTestId('chat-source-pill-file-lifecycle').textContent)
                .toContain('READY · v1');
        }, { timeout: 3_000 });
        expect(apiMocks.getFiles).toHaveBeenCalled();
    });

    it('keeps same-named uploads independently visible and selectable by file id', async () => {
        const onToggleFileSelection = vi.fn();
        renderInput(
            {
                onToggleFileSelection,
                selectedFileIds: new Set([
                    '11111111-1111-1111-1111-111111111111',
                    '22222222-2222-2222-2222-222222222222',
                ]),
            },
            [
                {
                    id: '11111111-1111-1111-1111-111111111111',
                    fileName: 'same-name.txt',
                    source: {
                        sourceId: 'source-1',
                        versionId: 'version-1',
                        contentHash: '1'.repeat(64),
                        status: 'READY',
                    },
                    sourceVersionNumber: 1,
                },
                {
                    id: '22222222-2222-2222-2222-222222222222',
                    fileName: 'same-name.txt',
                    source: {
                        sourceId: 'source-2',
                        versionId: 'version-2',
                        contentHash: '2'.repeat(64),
                        status: 'READY',
                    },
                    sourceVersionNumber: 1,
                },
            ]
        );

        expect(screen.getByTestId('chat-source-pill-11111111-1111-1111-1111-111111111111').textContent)
            .toContain('ID 11111111');
        expect(screen.getByTestId('chat-source-pill-22222222-2222-2222-2222-222222222222').textContent)
            .toContain('ID 22222222');

        fireEvent.click(screen.getByTestId('chat-source-picker'));
        const first = await screen.findByTestId('chat-source-option-11111111-1111-1111-1111-111111111111');
        const second = await screen.findByTestId('chat-source-option-22222222-2222-2222-2222-222222222222');
        expect(first.textContent).toContain('ID 11111111');
        expect(second.textContent).toContain('ID 22222222');

        fireEvent.click(first);
        fireEvent.click(second);
        expect(onToggleFileSelection).toHaveBeenNthCalledWith(1, '11111111-1111-1111-1111-111111111111');
        expect(onToggleFileSelection).toHaveBeenNthCalledWith(2, '22222222-2222-2222-2222-222222222222');
    });

    it('removes only the selected source whose pill remove button was activated', () => {
        const onToggleFileSelection = vi.fn();
        renderInput(
            {
                onToggleFileSelection,
                selectedFileIds: new Set(['file-1', 'file-2']),
            },
            [
                { id: 'file-1', fileName: 'requirements.md' },
                { id: 'file-2', fileName: 'architecture.md' },
            ]
        );

        fireEvent.click(screen.getByRole('button', { name: 'Убрать файл requirements.md из контекста' }));

        expect(onToggleFileSelection).toHaveBeenCalledTimes(1);
        expect(onToggleFileSelection).toHaveBeenCalledWith('file-1');
    });

    it('clears selected files after submitting a message with attachments', () => {
        const onSendMessage = vi.fn();
        const onClearSelection = vi.fn();
        renderInput(
            {
                onSendMessage,
                onClearSelection,
                selectedFileIds: new Set(['file-1']),
            },
            [{ id: 'file-1', fileName: 'requirements.md' }]
        );

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Summarize selected file');
        fireEvent.click(screen.getByRole('button', { name: 'Отправить запрос' }));

        expect(onSendMessage).toHaveBeenCalledWith(
            'Summarize selected file',
            ['file-1'],
            undefined,
            [],
            undefined,
            'AGENT',
            []
        );
        expect(onClearSelection).toHaveBeenCalled();
    });

    it('shows a text-only submit button without an Enter icon', () => {
        const tooltipRoot = document.createElement('div');
        tooltipRoot.id = 'tooltip-root';
        document.body.appendChild(tooltipRoot);
        renderInput();

        setEditorText(screen.getByRole('textbox'), 'Проверить подсказку');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' });
        const sendIcon = sendButton.querySelector('svg');
        const tooltipText = tooltipRoot.textContent;
        tooltipRoot.remove();

        expect(sendButton.textContent).toContain('Отправить');
        expect(sendIcon).toBeNull();
        expect(tooltipText).toContain('Отправить запрос (Enter)');
        expect(tooltipText).toContain('Новая строка (Shift + Enter)');
    });

    it('submits with Enter or Ctrl+Enter, but keeps Shift+Enter and IME composition in the composer', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Проверить сочетание клавиш');

        const plainEnter = createEvent.keyDown(editor, {
            key: 'Enter',
            bubbles: true,
            cancelable: true,
        });
        fireEvent(editor, plainEnter);

        expect(plainEnter.defaultPrevented).toBe(true);
        expect(onSendMessage).toHaveBeenCalledTimes(1);

        setEditorText(editor, 'Добавить перенос строки');
        const shiftEnter = createEvent.keyDown(editor, {
            key: 'Enter',
            shiftKey: true,
            bubbles: true,
            cancelable: true,
        });
        fireEvent(editor, shiftEnter);

        expect(shiftEnter.defaultPrevented).toBe(false);
        expect(onSendMessage).toHaveBeenCalledTimes(1);

        setEditorText(editor, 'Сохранить прежнее сочетание клавиш');
        const ctrlEnter = createEvent.keyDown(editor, {
            key: 'Enter',
            ctrlKey: true,
            bubbles: true,
            cancelable: true,
        });
        fireEvent(editor, ctrlEnter);

        expect(ctrlEnter.defaultPrevented).toBe(true);
        expect(onSendMessage).toHaveBeenCalledTimes(2);

        setEditorText(editor, 'Завершить ввод через IME');
        const composingEnter = createEvent.keyDown(editor, {
            key: 'Enter',
            isComposing: true,
            bubbles: true,
            cancelable: true,
        });
        fireEvent(editor, composingEnter);

        expect(composingEnter.defaultPrevented).toBe(false);
        expect(onSendMessage).toHaveBeenCalledTimes(2);
    });

    it('disables submit for an empty composer without context', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement;

        expect(sendButton.disabled).toBe(true);

        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });
        expect(onSendMessage).not.toHaveBeenCalled();

        setEditorText(editor, 'Проверить чеклист');
        expect(sendButton.disabled).toBe(false);
    });

    it('disables submit for an incomplete slash agent command', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement;

        setEditorText(editor, '/');

        expect(sendButton.disabled).toBe(true);
        expect(sendButton.title).toBe('Выберите агента или введите команду');
        expect(screen.getByText('Выберите агента')).toBeTruthy();

        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });
        expect(onSendMessage).not.toHaveBeenCalled();
    });

    it('shows an empty state when the agent filter has no matches', async () => {
        window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify([
            {
                id: 'custom-filter-agent',
                name: 'Filter Match Agent',
                description: 'Agent used to verify the picker filter.',
                prompt: 'Filter carefully.',
                createdAt: '2026-06-20T09:00:00.000Z',
                updatedAt: '2026-06-20T09:00:00.000Z',
            },
        ]));
        renderInput();

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вызвать агента' }));

        expect(await screen.findByText('Filter Match Agent')).toBeTruthy();

        insertTextAtCaret(editor, 'NO_SUCH_AGENT_E2E070');

        expect(await screen.findByText('Агенты не найдены')).toBeTruthy();
        expect(screen.queryByText('Filter Match Agent')).toBeNull();
    });

    it('does not open the slash agent picker for URL paths in plain text', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        editor.focus();

        insertTextAtCaret(editor, 'what is on http://localhost:8080/chat?sessionId=b47c75b9-0df7-4cdb-9eb6-722b76d0e333');

        expect(screen.queryByRole('menu')).toBeNull();
    });

    it('places prompt, upload, and file selection actions after the agent button', () => {
        renderInput();

        const toolbarButtons = screen.getAllByRole('button');
        const modeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас агент' });
        const agentButton = screen.getByRole('button', { name: 'Вызвать агента' });
        const promptButton = screen.getByRole('button', { name: 'Вставить промпт' });
        const uploadButton = screen.getByRole('button', { name: 'Прикрепить файл' });
        const fileButton = screen.getByRole('button', { name: 'Выбрать загруженный файл' });

        expect(agentButton.textContent).toBe('@');
        expect(toolbarButtons.indexOf(agentButton)).toBe(toolbarButtons.indexOf(modeButton) + 1);
        expect(toolbarButtons.indexOf(promptButton)).toBe(toolbarButtons.indexOf(agentButton) + 1);
        expect(toolbarButtons.indexOf(uploadButton)).toBe(toolbarButtons.indexOf(promptButton) + 1);
        expect(toolbarButtons.indexOf(fileButton)).toBe(toolbarButtons.indexOf(uploadButton) + 1);
    });

    it('defaults to agent mode and sends chat mode after toggling', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const modeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас агент' });
        expect(modeButton.getAttribute('aria-pressed')).toBe('true');
        expect(modeButton.textContent).toContain('Агент');

        fireEvent.click(modeButton);

        const chatModeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас чат' });
        expect(chatModeButton.getAttribute('aria-pressed')).toBe('false');
        expect(chatModeButton.textContent).toContain('Чат');

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Run the agent workflow');
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith('Run the agent workflow', undefined, undefined, [], undefined, 'CHAT', []);
    });

    it('sends the selected model name with the submitted message', async () => {
        apiMocks.getModels.mockResolvedValue([
            {
                name: 'mxbai-embed-large:latest',
                details: {
                    parameter_size: '334M',
                    quantization_level: 'F16',
                    family: 'bert',
                    families: ['bert'],
                },
            },
            {
                name: 'llama3.2:latest',
                details: {
                    parameter_size: '3B',
                    quantization_level: 'Q4_K_M',
                    family: 'llama',
                    families: ['llama'],
                },
            },
        ]);
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const modelButton = screen.getByRole('button', { name: /Выбрать модель/ });
        fireEvent.click(modelButton);
        const llamaOption = await screen.findByRole('menuitemradio', { name: /llama3\.2:latest/ });
        expect(screen.queryByRole('menuitemradio', { name: /mxbai-embed-large:latest/ })).toBeNull();
        fireEvent.click(llamaOption);

        await waitFor(() => {
            expect(modelButton.textContent).toContain('llama3.2:latest');
        });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Explain coverage gaps');
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith('Explain coverage gaps', undefined, undefined, [], 'llama3.2:latest', 'AGENT', []);
        expect(window.localStorage.getItem('chat.selectedModelName')).toBe('llama3.2:latest');
    });

    it('falls back to auto when the stored model is not available', async () => {
        window.localStorage.setItem('chat.selectedModelName', 'missing:model');
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        await waitFor(() => {
            expect(apiMocks.getModels).toHaveBeenCalled();
        });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Use the default model');
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith('Use the default model', undefined, undefined, [], undefined, 'AGENT', []);
    });

    it('clears a stored embedding model because it cannot be used for chat generation', async () => {
        window.localStorage.setItem('chat.selectedModelName', 'mxbai-embed-large:latest');
        apiMocks.getModels.mockResolvedValue([
            {
                name: 'mxbai-embed-large:latest',
                details: {
                    parameter_size: '334M',
                    quantization_level: 'F16',
                    family: 'bert',
                    families: ['bert'],
                },
            },
        ]);
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        await waitFor(() => {
            expect(window.localStorage.getItem('chat.selectedModelName')).toBeNull();
        });

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Use auto model');
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith('Use auto model', undefined, undefined, [], undefined, 'AGENT', []);
    });

    it('keeps the composer container free from conditional elevation classes', () => {
        const { container } = renderInput();

        expect(container.firstElementChild?.className).toContain('chatInputContainer');
        expect(container.firstElementChild?.className).not.toContain('inputElevated');
    });

    it('accepts messages beyond the legacy limit and enforces the shared safety ceiling', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement;

        setEditorText(editor, 'a'.repeat(4097));
        expect(screen.queryByText(/4097\//)).toBeNull();
        expect(sendButton.disabled).toBe(false);

        setEditorText(editor, 'a'.repeat(52_429));
        expect(screen.getByText('52429/65536')).toBeTruthy();
        expect(sendButton.disabled).toBe(false);

        setEditorText(editor, 'a'.repeat(65_537));
        expect(screen.getByText('65537/65536')).toBeTruthy();
        expect(sendButton.disabled).toBe(true);
    });
    it('shows the composer separator when the editable area needs vertical scrolling', async () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const scrollArea = editor.closest('[class*="editableScrollArea"]') as HTMLElement;
        const inputWrapper = editor.closest('[class*="inputWrapper"]') as HTMLElement;

        defineElementMetric(scrollArea, 'clientHeight', 80);
        defineElementMetric(scrollArea, 'scrollHeight', 240);

        setEditorText(editor, Array.from({ length: 12 }, (_, index) => `Line ${index + 1}`).join('\n'));

        await waitFor(() => {
            expect(inputWrapper.className).toContain('inputWrapperScrollable');
        });
    });

    it('keeps toolbar spacing when a scrollable composer is resized to its minimum', async () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const resizeHandle = screen.getByRole('separator');
        const scrollArea = editor.closest('[class*="editableScrollArea"]') as HTMLElement;
        const inputWrapper = resizeHandle.closest('[class*="inputWrapper"]') as HTMLElement;

        defineElementMetric(scrollArea, 'clientHeight', 48);
        defineElementMetric(scrollArea, 'scrollHeight', 240);
        Object.defineProperty(inputWrapper, 'getBoundingClientRect', {
            configurable: true,
            value: () => ({
                bottom: 220,
                height: 140,
                left: 0,
                right: 640,
                top: 80,
                width: 640,
                x: 0,
                y: 80,
                toJSON: () => undefined,
            }),
        });

        setEditorText(editor, Array.from({ length: 12 }, (_, index) => `Line ${index + 1}`).join('\n'));

        await waitFor(() => {
            expect(inputWrapper.className).toContain('inputWrapperScrollable');
        });

        const pointerDown = createEvent.pointerDown(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerDown, {
            button: { configurable: true, value: 0 },
            clientY: { configurable: true, value: 160 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerDown);

        const pointerMove = createEvent.pointerMove(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerMove, {
            clientY: { configurable: true, value: 360 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerMove);

        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).toBe('90px');
    });

    it('does not shrink an empty composer below its stable minimum height', () => {
        renderInput();

        const resizeHandle = screen.getByRole('separator');
        const inputWrapper = resizeHandle.closest('[class*="inputWrapper"]') as HTMLElement;
        Object.defineProperty(inputWrapper, 'getBoundingClientRect', {
            configurable: true,
            value: () => ({
                bottom: 164,
                height: 84,
                left: 0,
                right: 640,
                top: 80,
                width: 640,
                x: 0,
                y: 80,
                toJSON: () => undefined,
            }),
        });

        const pointerDown = createEvent.pointerDown(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerDown, {
            button: { configurable: true, value: 0 },
            clientY: { configurable: true, value: 160 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerDown);

        const pointerMove = createEvent.pointerMove(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerMove, {
            clientY: { configurable: true, value: 240 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerMove);

        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).toBe('84px');
    });

    it('uploads files pasted into the composer', () => {
        const onUpload = vi.fn();
        renderInput({ onUpload });

        const editor = screen.getByRole('textbox');
        const file = new File(['content'], 'evidence.txt', { type: 'text/plain' });
        const event = pasteIntoEditor(editor, { files: [file] });

        expect(event.defaultPrevented).toBe(true);
        expect(onUpload).toHaveBeenCalledWith(file);
    });

    it('sanitizes rich pasted content to plain text', () => {
        const onUpload = vi.fn();
        renderInput({ onUpload });

        const editor = screen.getByRole('textbox');
        const event = pasteIntoEditor(editor, {
            text: 'Plain pasted text',
            html: '<strong>Plain pasted text</strong>',
        });

        expect(event.defaultPrevented).toBe(true);
        expect(editor.textContent).toContain('Plain pasted text');
        expect(editor.querySelector('strong')).toBeNull();
        expect(onUpload).not.toHaveBeenCalled();
    });

    it('shows compact context chips for selected files and mentions', () => {
        renderInput(
            { selectedFileIds: new Set(['file-1']) },
            [{ id: 'file-1', fileName: 'requirements.md' }]
        );

        const editor = screen.getByRole('textbox');
        const agentMention = document.createElement('span');
        agentMention.className = 'agent-lozenge';
        agentMention.textContent = '/test-designer';
        const knowledgeMention = document.createElement('span');
        knowledgeMention.className = 'knowledge-lozenge';
        knowledgeMention.textContent = '@Release policy';

        editor.append(agentMention, knowledgeMention);
        fireEvent.input(editor);

        expect(screen.getByText('requirements.md')).toBeTruthy();
        expect(screen.getByText('1 агент')).toBeTruthy();
        expect(screen.getByText('1 источник')).toBeTruthy();
        expect(
            screen.getByRole('button', { name: 'Вставить промпт' }).compareDocumentPosition(screen.getByText('1 агент')) &
                Node.DOCUMENT_POSITION_FOLLOWING
        ).toBeTruthy();
    });

    it('keeps existing knowledge mentions when adding another source', async () => {
        apiMocks.getKnowledgePages.mockResolvedValue([
            { id: 'page-alpha', title: 'RAG Alpha', content: 'Alpha context' },
            { id: 'page-beta', title: 'RAG Beta', content: 'Beta context' },
        ]);
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        editor.focus();
        insertTextAtCaret(editor, '@');

        fireEvent.mouseDown(await screen.findByText('RAG Alpha'), { button: 0 });
        expect(editor.querySelectorAll('.knowledge-lozenge')).toHaveLength(1);

        insertTextAtCaret(editor, '@');
        fireEvent.mouseDown(await screen.findByText('RAG Beta'), { button: 0 });

        expect(editor.querySelectorAll('.knowledge-lozenge')).toHaveLength(2);

        insertTextAtCaret(editor, 'Compare both sources');
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith(
            'Compare both sources',
            undefined,
            ['page-alpha', 'page-beta'],
            [],
            undefined,
            'AGENT',
            []
        );
    });

    it('sends every selected custom agent mention with the message', () => {
        window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify([
            {
                id: 'custom-alpha',
                name: 'E2EMultiAlpha',
                description: 'Alpha description',
                prompt: 'Alpha prompt',
                modelName: 'alpha-model',
                createdAt: '2026-06-19T09:00:00.000Z',
                updatedAt: '2026-06-19T09:00:00.000Z',
            },
            {
                id: 'custom-beta',
                name: 'E2EMultiBeta',
                description: 'Beta description',
                prompt: 'Beta prompt',
                createdAt: '2026-06-19T09:01:00.000Z',
                updatedAt: '2026-06-19T09:01:00.000Z',
            },
        ]));

        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        const alphaMention = document.createElement('span');
        alphaMention.className = 'agent-lozenge';
        alphaMention.textContent = '/E2EMultiAlpha';
        alphaMention.dataset.agent = 'E2EMultiAlpha';
        alphaMention.dataset.customAgentId = 'custom-alpha';

        const betaMention = document.createElement('span');
        betaMention.className = 'agent-lozenge';
        betaMention.textContent = '/E2EMultiBeta';
        betaMention.dataset.agent = 'E2EMultiBeta';
        betaMention.dataset.customAgentId = 'custom-beta';

        editor.append(
            alphaMention,
            document.createTextNode('\u00A0'),
            betaMention,
            document.createTextNode('\u00A0Run combined review')
        );
        Object.defineProperty(editor, 'innerText', {
            configurable: true,
            get: () => '/E2EMultiAlpha\u00A0/E2EMultiBeta\u00A0Run combined review',
        });
        fireEvent.input(editor);

        expect(screen.getByText('2 агента')).toBeTruthy();

        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith(
            '/E2EMultiAlpha\u00A0/E2EMultiBeta\u00A0Run combined review',
            undefined,
            undefined,
            [],
            undefined,
            'AGENT',
            [
                {
                    id: 'custom-alpha',
                    name: 'E2EMultiAlpha',
                    description: 'Alpha description',
                    prompt: 'Alpha prompt',
                    modelName: 'alpha-model',
                    skillIds: [],
                    custom: true,
                },
                {
                    id: 'custom-beta',
                    name: 'E2EMultiBeta',
                    description: 'Beta description',
                    prompt: 'Beta prompt',
                    modelName: undefined,
                    skillIds: [],
                    custom: true,
                },
            ]
        );
    });

    it('sends selected custom agent skill ids with the chat mention', () => {
        window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify([
            {
                id: 'custom-alpha',
                name: 'SkillfulAgent',
                description: 'Agent with skills',
                prompt: 'Use attached skills.',
                skillIds: ['skill-review'],
                createdAt: '2026-06-19T09:00:00.000Z',
                updatedAt: '2026-06-19T09:00:00.000Z',
            },
        ]));

        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        const mention = document.createElement('span');
        mention.className = 'agent-lozenge';
        mention.textContent = '/SkillfulAgent';
        mention.dataset.agent = 'SkillfulAgent';
        mention.dataset.customAgentId = 'custom-alpha';

        editor.append(mention, document.createTextNode('\u00A0Review this test'));
        Object.defineProperty(editor, 'innerText', {
            configurable: true,
            get: () => '/SkillfulAgent\u00A0Review this test',
        });
        fireEvent.input(editor);
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledWith(
            '/SkillfulAgent\u00A0Review this test',
            undefined,
            undefined,
            [],
            undefined,
            'AGENT',
            [
                {
                    id: 'custom-alpha',
                    name: 'SkillfulAgent',
                    description: 'Agent with skills',
                    prompt: 'Use attached skills.',
                    modelName: undefined,
                    skillIds: ['skill-review'],
                    custom: true,
                },
            ]
        );
    });

    it('removes the transient prompt trigger when closing an empty prompt picker', async () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const promptDialog = screen.getByRole('dialog', { name: 'Выбрать промпт' });
        expect(screen.getByText('Промпты не найдены')).toBeTruthy();
        expect(within(promptDialog).getByRole('button', { name: 'Популярные' })).toBeTruthy();
        expect(within(promptDialog).getByRole('button', { name: 'Отправить' })).toBeTruthy();

        fireEvent.keyDown(editor, { key: 'Escape' });

        await waitFor(() => {
            expect(screen.queryByText('Промпты не найдены')).toBeNull();
        });
        expect(editor.textContent).toBe('');
    });

    it('closes the agent picker with Escape and clears the toolbar trigger', async () => {
        window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify([
            {
                id: 'custom-escape-agent',
                name: 'Esc Agent',
                description: 'Agent for escape handling',
                prompt: 'Use escape correctly.',
                createdAt: '2026-06-20T09:00:00.000Z',
                updatedAt: '2026-06-20T09:00:00.000Z',
            },
        ]));
        renderInput();

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вызвать агента' }));

        expect(await screen.findByText('Esc Agent')).toBeTruthy();
        expect(editor.textContent).toBe('/');

        fireEvent.keyDown(document, { key: 'Escape' });

        await waitFor(() => {
            expect(screen.queryByText('Esc Agent')).toBeNull();
        });
        expect(editor.textContent).toBe('');
    });

    it('closes the model menu with global Escape', async () => {
        apiMocks.getModels.mockResolvedValue([
            {
                name: 'llama3.2',
                model: 'llama3.2',
                size: 1_000_000,
                details: { family: 'llama', parameter_size: '3B' },
            },
        ]);
        renderInput();

        fireEvent.click(screen.getByRole('button', { name: /Выбрать модель/ }));

        expect(await screen.findByRole('menu', { name: 'Выбор модели' })).toBeTruthy();

        fireEvent.keyDown(document, { key: 'Escape' });

        await waitFor(() => {
            expect(screen.queryByRole('menu', { name: 'Выбор модели' })).toBeNull();
        });
    });

    it('closes the prompt picker when clicking outside', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([makePrompt()]);
        renderInput();

        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        expect(await screen.findByRole('dialog', { name: 'Выбрать промпт' })).toBeTruthy();

        fireEvent.pointerDown(document.body);

        await waitFor(() => {
            expect(screen.queryByRole('dialog', { name: 'Выбрать промпт' })).toBeNull();
        });
    });

    it('lets prompt picker options use auto height instead of compact toolbar height', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([makePrompt()]);
        renderInput();

        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const options = await screen.findAllByRole('option');

        expect(options[0].getAttribute('data-button-height')).toBe('auto');
    });

    it('shows a search clear button only when the prompt search has text', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([makePrompt()]);
        renderInput();

        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const searchInput = await screen.findByPlaceholderText('Поиск') as HTMLInputElement;

        expect(screen.queryByRole('button', { name: 'Очистить поиск' })).toBeNull();
        fireEvent.change(searchInput, { target: { value: 'аудит' } });

        const clearButton = await screen.findByRole('button', { name: 'Очистить поиск' });
        expect(clearButton.getAttribute('data-button-height')).toBe('auto');
        fireEvent.click(clearButton);

        expect(searchInput.value).toBe('');
        expect(screen.queryByRole('button', { name: 'Очистить поиск' })).toBeNull();
    });

    it('opens the prompt picker when typing the hash trigger', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([makePrompt()]);
        renderInput();

        const editor = screen.getByRole('textbox');
        const trigger = document.createTextNode('#');
        editor.appendChild(trigger);
        const range = document.createRange();
        range.setStart(trigger, 1);
        range.collapse(true);
        const selection = window.getSelection();
        selection?.removeAllRanges();
        selection?.addRange(range);

        fireEvent.input(editor);

        expect(await screen.findByRole('dialog', { name: 'Выбрать промпт' })).toBeTruthy();
        expect(await screen.findByText('Аудит критериев приемки')).toBeTruthy();
        expect(document.activeElement).toBe(editor);
    });

    it('removes the prompt context pill when all editor text is deleted', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([
            makePrompt({
                content: 'Готовый текст без переменных',
                variables: [],
            }),
        ]);
        renderInput();

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const promptOptions = await screen.findAllByText('Аудит критериев приемки');
        fireEvent.click(promptOptions[0]);

        expect(await screen.findByText('1 промпт')).toBeTruthy();

        editor.textContent = '';
        fireEvent.input(editor);

        await waitFor(() => {
            expect(screen.queryByText('1 промпт')).toBeNull();
        });
        expect(editor.textContent).toBe('');
    });

    it('keeps a URL prompt in the editor when the app remounts routes by search', async () => {
        window.history.replaceState(null, '', '/chat?sessionId=session-1&promptId=prompt-url');
        promptApiMocks.getAllPrompts.mockResolvedValue([
            makePrompt({
                id: 'prompt-url',
                name: 'что содержит файл?',
                content: 'что содержит файл?',
                variables: [],
            }),
        ]);

        renderKeyedInput();

        const editor = screen.getByRole('textbox');

        await waitFor(() => {
            expect(editor.textContent).toBe('что содержит файл?');
        });
        expect(await screen.findByText('1 промпт')).toBeTruthy();
        expect(window.location.search).toBe('?sessionId=session-1');
    });

    it('sends a prompt directly from the picker in send mode', async () => {
        const onSendMessage = vi.fn();
        promptApiMocks.getAllPrompts.mockResolvedValue([
            makePrompt({
                id: 'prompt-send',
                name: 'что содержит файл?',
                content: 'что содержит файл?',
                variables: [],
                usageCount: 2,
            }),
        ]);
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const promptDialog = await screen.findByRole('dialog', { name: 'Выбрать промпт' });
        fireEvent.click(within(promptDialog).getByRole('button', { name: 'Отправить' }));
        fireEvent.click(within(promptDialog).getByRole('option', { name: /что содержит файл/ }));

        await waitFor(() => {
            expect(onSendMessage).toHaveBeenCalledWith(
                'что содержит файл?',
                undefined,
                undefined,
                [
                    expect.objectContaining({
                        promptId: 'prompt-send',
                        promptName: 'что содержит файл?',
                        variables: {},
                        insertMode: 'send',
                    }),
                ],
                undefined,
                'AGENT'
            );
        });
        expect(promptApiMocks.incrementUsage).not.toHaveBeenCalled();
        expect(editor.textContent).toBe('');
    });

    it('closes the prompt picker and cleans the trigger after canceling variable input', async () => {
        promptApiMocks.getAllPrompts.mockResolvedValue([makePrompt()]);
        renderInput();

        const editor = screen.getByRole('textbox');
        fireEvent.click(screen.getByRole('button', { name: 'Вставить промпт' }));
        const promptOptions = await screen.findAllByText('Аудит критериев приемки');
        fireEvent.click(promptOptions[0]);

        expect(await screen.findByRole('dialog', { name: 'Заполнить переменные промпта' })).toBeTruthy();
        fireEvent.click(screen.getByRole('button', { name: 'Отмена' }));

        await waitFor(() => {
            expect(screen.queryByRole('dialog', { name: 'Заполнить переменные промпта' })).toBeNull();
        });
        expect(screen.queryByText('Аудит критериев приемки')).toBeNull();
        expect(editor.textContent).toBe('');
    });

    it('shows distinct disabled states for uploading, streaming, and over-limit input', async () => {
        const onStopGenerating = vi.fn();
        const onRequestRuntimeStatus = vi.fn();
        const onSteerRuntime = vi.fn().mockResolvedValue(true);
        const onApproveRuntime = vi.fn();
        const onRejectRuntime = vi.fn();
        const onCancelRuntime = vi.fn();
        const onResumeRuntime = vi.fn();
        const { rerender } = renderInput({
            isUploading: true,
            onStopGenerating,
            onRequestRuntimeStatus,
            onSteerRuntime,
            onApproveRuntime,
            onRejectRuntime,
            onCancelRuntime,
            onResumeRuntime,
        });

        expect(screen.getByText('Файл загружается')).toBeTruthy();
        expect((screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement).disabled).toBe(true);

        const queryClient = new QueryClient({
            defaultOptions: {
                queries: {
                    retry: false,
                },
            },
        });

        rerender(
            <QueryClientProvider client={queryClient}>
                <RouterProvider>
                    <ChatInput
                        onSendMessage={vi.fn()}
                        onStopGenerating={onStopGenerating}
                        onRequestRuntimeStatus={onRequestRuntimeStatus}
                        onSteerRuntime={onSteerRuntime}
                        onApproveRuntime={onApproveRuntime}
                        onRejectRuntime={onRejectRuntime}
                        onCancelRuntime={onCancelRuntime}
                        onResumeRuntime={onResumeRuntime}
                        onUpload={vi.fn()}
                        uploadFailures={[]}
                        onRetryUpload={vi.fn()}
                        onDismissUpload={vi.fn()}
                        onToggleFileSelection={vi.fn()}
                        isLoading={true}
                        isUploading={false}
                        selectedFileIds={new Set()}
                        onClearSelection={vi.fn()}
                        layoutMode="full"
                    />
                </RouterProvider>
            </QueryClientProvider>
        );

        expect(screen.getByText('Сессия занята: сообщение можно отправить после завершения. Команды управления доступны.')).toBeTruthy();
        const stopButton = screen.getByRole('button', { name: 'Остановить генерацию' }) as HTMLButtonElement;
        expect(stopButton.disabled).toBe(false);
        const statusButton = screen.getByRole('button', { name: 'Проверить статус агентского режима' }) as HTMLButtonElement;
        expect(statusButton.disabled).toBe(false);
        const editor = screen.getByRole('textbox');
        const steerButton = screen.getByRole('button', { name: 'Отправить уточняющую инструкцию' }) as HTMLButtonElement;
        expect(steerButton.disabled).toBe(false);
        fireEvent.click(steerButton);
        await waitFor(() => expect(onSteerRuntime).toHaveBeenCalledWith(''));
        onSteerRuntime.mockClear();
        editor.textContent = 'prefer the shorter plan';
        fireEvent.input(editor);
        expect(steerButton.disabled).toBe(false);
        fireEvent.click(steerButton);
        await waitFor(() => expect(onSteerRuntime).toHaveBeenCalledWith('prefer the shorter plan'));
        expect(editor.textContent).toBe('');
        fireEvent.click(statusButton);
        expect(onRequestRuntimeStatus).toHaveBeenCalled();
        const runtimeActionsButton = screen.getByRole('button', { name: 'Действия агентского режима' }) as HTMLButtonElement;
        expect(runtimeActionsButton.disabled).toBe(false);
        fireEvent.click(runtimeActionsButton);
        expect(screen.queryByRole('menuitem', { name: /Подтвердить действие/ })).toBeNull();
        expect(screen.queryByRole('menuitem', { name: /Отклонить действие/ })).toBeNull();
        expect(onApproveRuntime).not.toHaveBeenCalled();
        expect(onRejectRuntime).not.toHaveBeenCalled();
        fireEvent.mouseDown(screen.getByRole('menuitem', { name: /Отменить выполнение/ }));
        expect(onCancelRuntime).toHaveBeenCalled();
        fireEvent.click(runtimeActionsButton);
        fireEvent.mouseDown(screen.getByRole('menuitem', { name: /Возобновить выполнение/ }));
        expect(onResumeRuntime).toHaveBeenCalled();
        fireEvent.click(stopButton);
        expect(onStopGenerating).toHaveBeenCalled();
    });

    it('allows the newly rendered stop control to cancel generation immediately', () => {
        const onSendMessage = vi.fn();
        const onStopGenerating = vi.fn();
        const queryClient = new QueryClient({
            defaultOptions: {
                queries: {
                    retry: false,
                },
            },
        });

        const Harness = () => {
            const [isLoading, setIsLoading] = useState(false);
            return (
                <QueryClientProvider client={queryClient}>
                    <RouterProvider>
                        <ChatInput
                            onSendMessage={(...args) => {
                                onSendMessage(...args);
                                setIsLoading(true);
                            }}
                            onStopGenerating={onStopGenerating}
                            onRequestRuntimeStatus={vi.fn()}
                            onSteerRuntime={vi.fn()}
                            onApproveRuntime={vi.fn()}
                            onRejectRuntime={vi.fn()}
                            onCancelRuntime={vi.fn()}
                            onResumeRuntime={vi.fn()}
                            onUpload={vi.fn()}
                            uploadFailures={[]}
                            onRetryUpload={vi.fn()}
                            onDismissUpload={vi.fn()}
                            onToggleFileSelection={vi.fn()}
                            isLoading={isLoading}
                            isUploading={false}
                            selectedFileIds={new Set()}
                            onClearSelection={vi.fn()}
                            layoutMode="full"
                        />
                    </RouterProvider>
                </QueryClientProvider>
            );
        };

        render(<Harness />);

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Отправить один раз');
        fireEvent.click(screen.getByRole('button', { name: 'Отправить запрос' }));

        expect(onSendMessage).toHaveBeenCalledTimes(1);
        const stopButton = screen.getByRole('button', { name: 'Остановить генерацию' });
        fireEvent.click(stopButton);

        expect(onStopGenerating).toHaveBeenCalledTimes(1);
    });

    it('keeps pasted multiline plain text and updates the character counter', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const multiline = ['Первая строка', 'Вторая строка', 'Третья строка'].join('\n');
        const event = pasteIntoEditor(editor, { text: multiline });

        expect(event.defaultPrevented).toBe(true);
        expect(editor.textContent).toContain('Первая строка');
        expect(editor.textContent).toContain('Вторая строка');
        expect(editor.textContent).toContain('Третья строка');
    });

    it('keeps the top-edge resize handle available for any input length', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const resizeHandle = screen.getByRole('separator');
        const inputWrapper = resizeHandle.closest('[class*="inputWrapper"]') as HTMLElement;
        Object.defineProperty(inputWrapper, 'getBoundingClientRect', {
            configurable: true,
            value: () => ({
                bottom: 180,
                height: 100,
                left: 0,
                right: 640,
                top: 80,
                width: 640,
                x: 0,
                y: 80,
                toJSON: () => undefined,
            }),
        });

        expect(inputWrapper.className).toContain('inputWrapperResizable');
        expect(screen.queryByRole('button', { name: 'Развернуть поле ввода' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Свернуть поле ввода' })).toBeNull();

        const pointerDown = createEvent.pointerDown(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerDown, {
            button: { configurable: true, value: 0 },
            clientY: { configurable: true, value: 240 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerDown);

        const pointerMove = createEvent.pointerMove(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperties(pointerMove, {
            clientY: { configurable: true, value: 160 },
            pointerId: { configurable: true, value: 1 },
        });
        fireEvent(resizeHandle, pointerMove);

        const pointerUp = createEvent.pointerUp(resizeHandle, { bubbles: true, cancelable: true });
        Object.defineProperty(pointerUp, 'pointerId', { configurable: true, value: 1 });
        fireEvent(resizeHandle, pointerUp);

        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).toBe('180px');
        expect(inputWrapper.className).toContain('inputWrapperResized');

        setEditorText(editor, 'Одна строка');

        expect(screen.getByRole('separator')).toBeTruthy();
        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).toBe('180px');
    });

    it('keeps a repeat resize target under the cursor after double-click resizing', () => {
        const { container } = renderInput();

        const resizeHandle = screen.getByRole('separator');
        const inputWrapper = resizeHandle.closest('[class*="inputWrapper"]') as HTMLElement;
        Object.defineProperty(inputWrapper, 'getBoundingClientRect', {
            configurable: true,
            value: () => ({
                bottom: 400,
                height: 100,
                left: 20,
                right: 660,
                top: 300,
                width: 640,
                x: 20,
                y: 300,
                toJSON: () => undefined,
            }),
        });

        fireEvent.doubleClick(resizeHandle, { clientX: 120, clientY: 300 });

        const repeatHandle = container.querySelector('[class*="inputResizeRepeatHandle"]') as HTMLElement;
        expect(repeatHandle).toBeTruthy();
        expect(getComputedStyle(repeatHandle).left).toBe('32px');
        expect(getComputedStyle(repeatHandle).top).toBe('294px');
        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).not.toBe('84px');

        fireEvent.doubleClick(repeatHandle, { clientX: 120, clientY: 300 });

        expect(getComputedStyle(inputWrapper).getPropertyValue('--composer-resized-height')).toBe('84px');
    });

    it('cycles through sent message history with arrow keys from an empty composer', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');

        editor.textContent = 'first prompt';
        fireEvent.input(editor);
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        editor.textContent = 'second prompt';
        fireEvent.input(editor);
        fireEvent.keyDown(editor, { key: 'Enter', ctrlKey: true });

        expect(onSendMessage).toHaveBeenCalledTimes(2);
        expect(editor.textContent).toBe('');

        fireEvent.keyDown(editor, { key: 'ArrowUp' });
        expect(editor.textContent).toBe('second prompt');

        fireEvent.keyDown(editor, { key: 'ArrowUp' });
        expect(editor.textContent).toBe('first prompt');

        fireEvent.keyDown(editor, { key: 'ArrowDown' });
        expect(editor.textContent).toBe('second prompt');

        fireEvent.keyDown(editor, { key: 'ArrowDown' });
        expect(editor.textContent).toBe('');
    });

    it('shows the limit state only after a paste exceeds the shared safety ceiling', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const longText = 'a'.repeat(65_537);
        const event = pasteIntoEditor(editor, { text: longText });

        expect(event.defaultPrevented).toBe(true);
        expect(screen.getByText('65537/65536')).toBeTruthy();
        expect(screen.getByText('Сократите запрос')).toBeTruthy();
        expect((screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement).disabled).toBe(true);
    });
});
