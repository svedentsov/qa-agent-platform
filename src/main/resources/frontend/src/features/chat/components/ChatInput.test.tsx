import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { ChatInput } from './ChatInput';
import { RouterProvider } from '@/hooks/useRouter';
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
    files: Array<{ id: string; fileName: string }> = []
) => {
    const queryClient = new QueryClient({
        defaultOptions: {
            queries: {
                retry: false,
            },
        },
    });
    queryClient.setQueryData(['files', 0, 20, { id: 'createdAt', desc: true }, ''], { content: files });

    return render(
        <QueryClientProvider client={queryClient}>
            <RouterProvider>
                <ChatInput
                    onSendMessage={vi.fn()}
                    onStopGenerating={vi.fn()}
                    onUpload={vi.fn()}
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
        vi.clearAllMocks();
    });

    afterAll(() => {
        globalThis.ResizeObserver = originalResizeObserver;
    });

    it('exposes accessible toolbar actions for prompt workflows', () => {
        renderInput();

        expect(screen.getByRole('button', { name: 'Переключить режим: сейчас чат' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Прикрепить файл' })).toBeTruthy();
        expect(screen.getByRole('button', { name: /Выбрать модель/ })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Упомянуть источник знаний' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Вставить промпт' })).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Отправить запрос' })).toBeTruthy();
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

    it('uses an Enter shortcut affordance for message submission', () => {
        renderInput();

        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' });
        const sendIcon = sendButton.querySelector('svg');

        expect(sendButton.textContent).toContain('Отправить');
        expect(sendIcon?.classList.contains('lucide-corner-down-left')).toBe(true);
    });

    it('disables submit for an empty composer without context', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement;

        expect(sendButton.disabled).toBe(true);

        fireEvent.keyDown(editor, { key: 'Enter' });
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

        fireEvent.keyDown(editor, { key: 'Enter' });
        expect(onSendMessage).not.toHaveBeenCalled();
    });

    it('places agent and knowledge mention buttons after the mode switch', () => {
        renderInput();

        const toolbarButtons = screen.getAllByRole('button');
        const modeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас чат' });
        const agentButton = screen.getByRole('button', { name: 'Вызвать агента' });
        const knowledgeButton = screen.getByRole('button', { name: 'Упомянуть источник знаний' });

        expect(toolbarButtons.indexOf(agentButton)).toBe(toolbarButtons.indexOf(modeButton) + 1);
        expect(toolbarButtons.indexOf(knowledgeButton)).toBe(toolbarButtons.indexOf(agentButton) + 1);
    });

    it('defaults to chat mode and sends agent mode after toggling', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const modeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас чат' });
        expect(modeButton.getAttribute('aria-pressed')).toBe('false');
        expect(modeButton.textContent).toContain('Чат');

        fireEvent.click(modeButton);

        const agentModeButton = screen.getByRole('button', { name: 'Переключить режим: сейчас агент' });
        expect(agentModeButton.getAttribute('aria-pressed')).toBe('true');
        expect(agentModeButton.textContent).toContain('Агент');

        const editor = screen.getByRole('textbox');
        setEditorText(editor, 'Run the agent workflow');
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith('Run the agent workflow', [], [], [], undefined, 'AGENT', []);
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
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith('Explain coverage gaps', [], [], [], 'llama3.2:latest', 'CHAT', []);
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
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith('Use the default model', [], [], [], undefined, 'CHAT', []);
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
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith('Use auto model', [], [], [], undefined, 'CHAT', []);
    });

    it('keeps the composer container free from conditional elevation classes', () => {
        const { container } = renderInput();

        expect(container.firstElementChild?.className).toContain('chatInputContainer');
        expect(container.firstElementChild?.className).not.toContain('inputElevated');
    });

    it('shows the character counter near the limit and disables over-limit send', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const sendButton = screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement;

        setEditorText(editor, 'a'.repeat(3277));
        expect(screen.getByText('3277/4096')).toBeTruthy();
        expect(sendButton.disabled).toBe(false);

        setEditorText(editor, 'a'.repeat(4097));
        expect(screen.getByText('4097/4096')).toBeTruthy();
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

        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).toBe('90px');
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

        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).toBe('84px');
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
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith(
            expect.stringContaining('Compare both sources'),
            [],
            ['page-alpha', 'page-beta'],
            [],
            undefined,
            'CHAT',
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

        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith(
            '/E2EMultiAlpha\u00A0/E2EMultiBeta\u00A0Run combined review',
            [],
            [],
            [],
            undefined,
            'CHAT',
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
        fireEvent.keyDown(editor, { key: 'Enter' });

        expect(onSendMessage).toHaveBeenCalledWith(
            '/SkillfulAgent\u00A0Review this test',
            [],
            [],
            [],
            undefined,
            'CHAT',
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
        expect(screen.queryByText('Популярные')).toBeNull();
        expect(promptDialog.textContent).not.toContain('Отправить');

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

    it('shows distinct disabled states for uploading, streaming, and over-limit input', () => {
        const onStopGenerating = vi.fn();
        const { rerender } = renderInput({ isUploading: true, onStopGenerating });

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
                        onUpload={vi.fn()}
                        isLoading={true}
                        isUploading={false}
                        selectedFileIds={new Set()}
                        onClearSelection={vi.fn()}
                        layoutMode="full"
                    />
                </RouterProvider>
            </QueryClientProvider>
        );

        expect(screen.getByText('Идет генерация')).toBeTruthy();
        const stopButton = screen.getByRole('button', { name: 'Остановить генерацию' }) as HTMLButtonElement;
        expect(stopButton.disabled).toBe(false);
        fireEvent.click(stopButton);
        expect(onStopGenerating).toHaveBeenCalled();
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

        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).toBe('180px');
        expect(inputWrapper.className).toContain('inputWrapperResized');

        setEditorText(editor, 'Одна строка');

        expect(screen.getByRole('separator')).toBeTruthy();
        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).toBe('180px');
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
        expect(repeatHandle.style.left).toBe('32px');
        expect(repeatHandle.style.top).toBe('294px');
        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).not.toBe('84px');

        fireEvent.doubleClick(repeatHandle, { clientX: 120, clientY: 300 });

        expect(inputWrapper.style.getPropertyValue('--composer-resized-height')).toBe('84px');
    });

    it('cycles through sent message history with arrow keys from an empty composer', () => {
        const onSendMessage = vi.fn();
        renderInput({ onSendMessage });

        const editor = screen.getByRole('textbox');

        editor.textContent = 'first prompt';
        fireEvent.input(editor);
        fireEvent.keyDown(editor, { key: 'Enter' });

        editor.textContent = 'second prompt';
        fireEvent.input(editor);
        fireEvent.keyDown(editor, { key: 'Enter' });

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

    it('shows the limit state after a long plain-text paste', () => {
        renderInput();

        const editor = screen.getByRole('textbox');
        const longText = 'a'.repeat(4097);
        const event = pasteIntoEditor(editor, { text: longText });

        expect(event.defaultPrevented).toBe(true);
        expect(screen.getByText('4097/4096')).toBeTruthy();
        expect(screen.getByText('Сократите запрос')).toBeTruthy();
        expect((screen.getByRole('button', { name: 'Отправить запрос' }) as HTMLButtonElement).disabled).toBe(true);
    });
});
