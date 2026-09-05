import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Message } from '../../../types';
import { useChatPreferencesStore } from '../../../state/useChatPreferencesStore';
import { useStreamingStore } from '../../../state/streamingStore';
import { ChatMessage } from './ChatMessage';

const apiMocks = vi.hoisted(() => ({
    getAgentRuntimeApproval: vi.fn(),
    approveAgentRuntimeApproval: vi.fn(),
    rejectAgentRuntimeApproval: vi.fn(),
    getAgentRuntimeUpdateProposal: vi.fn(),
    approveAgentRuntimeUpdateProposal: vi.fn(),
    rejectAgentRuntimeUpdateProposal: vi.fn(),
    resumeAgentRuntimeCheckpoint: vi.fn(),
    createAgentTaskWorkspace: vi.fn(),
    startAgentTaskWorkspaceRun: vi.fn(),
}));

vi.mock('../../../api', () => ({
    api: {
        getAgentRuntimeApproval: apiMocks.getAgentRuntimeApproval,
        approveAgentRuntimeApproval: apiMocks.approveAgentRuntimeApproval,
        rejectAgentRuntimeApproval: apiMocks.rejectAgentRuntimeApproval,
        getAgentRuntimeUpdateProposal: apiMocks.getAgentRuntimeUpdateProposal,
        approveAgentRuntimeUpdateProposal: apiMocks.approveAgentRuntimeUpdateProposal,
        rejectAgentRuntimeUpdateProposal: apiMocks.rejectAgentRuntimeUpdateProposal,
        resumeAgentRuntimeCheckpoint: apiMocks.resumeAgentRuntimeCheckpoint,
        createAgentTaskWorkspace: apiMocks.createAgentTaskWorkspace,
        startAgentTaskWorkspaceRun: apiMocks.startAgentTaskWorkspaceRun,
    },
}));

const navigate = vi.fn();

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        pathname: '/chat',
        search: '',
        sessionId: 'session-1',
        navigate,
    }),
}));

const userMessage: Message = {
    id: 'message-1',
    type: 'user',
    text: '222',
    createdAt: '2026-04-25T10:00:00.000Z',
    promptUsages: [
        {
            promptId: 'prompt-1',
            promptName: '11111',
            renderedContentHash: 'abc123',
            insertMode: 'send',
        },
    ],
};

const actions = {
    onStartEdit: vi.fn(),
    onCancelEdit: vi.fn(),
    onRegenerate: vi.fn(),
    onUpdateContent: vi.fn(),
    onDelete: vi.fn(),
    onSelectBranch: vi.fn(),
    onSendFeedback: vi.fn(),
};

const expandAgentProcess = () => {
    fireEvent.click(screen.getByText('Процесс выполнения агентского сценария'));
};

describe('ChatMessage', () => {
    beforeEach(() => {
        apiMocks.getAgentRuntimeApproval.mockResolvedValue({
            id: 'approval-123',
            actionToApprove: 'CALL_AGENT curation-action',
            status: 'PENDING',
        });
        apiMocks.getAgentRuntimeUpdateProposal.mockResolvedValue({
            id: 'proposal-123',
            proposalType: 'SKILL_UPDATE',
            status: 'PENDING',
            targetRef: 'skill:api-e2e',
            summary: 'Добавить чек-лист повторных попыток',
            payloadRedacted: true,
            detailsRedacted: true,
        });
        apiMocks.resumeAgentRuntimeCheckpoint.mockResolvedValue({
            taskId: 'task-checkpoint-1',
            sessionId: 'session-1',
            status: 'RESUMED',
            answer: 'E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT',
            marker: 'E2E040_RECOVERABLE',
            resumed: true,
        });
    });

    afterEach(() => {
        cleanup();
        document.getElementById('tooltip-root')?.remove();
        vi.useRealTimers();
        useChatPreferencesStore.setState({
            contentLayout: 'full',
            showGenerationMetrics: true,
        });
        useStreamingStore.setState({
            activeStreams: new Map(),
            abortControllers: new Map(),
        });
        vi.clearAllMocks();
    });

    it('shows a terminal stream error before the persisted assistant message is refetched', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-source-error',
            type: 'assistant',
            text: '',
            createdAt: '2026-07-19T10:00:00.000Z',
            isStreaming: true,
        };
        useStreamingStore.setState({
            activeStreams: new Map([['assistant-source-error', {
                taskId: null,
                sessionId: 'session-1',
                statusText: null,
                thinkingSteps: [],
                startTime: Date.now(),
                text: '',
                workflowTrace: [],
                error: 'The selected source is unavailable.',
                assistantOutcome: 'FAILED',
                errorCode: 'INTEGRITY_FAILURE',
            }]]),
        });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText(/The selected source is unavailable\./)).toBeTruthy();
        expect(screen.getByRole('alert').getAttribute('aria-atomic')).toBe('true');
    });

    it('does not render prompt usage details on sent user messages', () => {
        const queryClient = new QueryClient();

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={userMessage}
                    isLastInTurn={false}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('222')).toBeTruthy();
        expect(screen.queryByText('11111')).toBeNull();
        expect(screen.queryByRole('link', { name: 'Открыть промпт 11111' })).toBeNull();
        expect(navigate).not.toHaveBeenCalled();
    });

    it('renders only time in message meta for today messages', () => {
        vi.setSystemTime(new Date(2026, 3, 25, 12, 0));
        const queryClient = new QueryClient();
        const todayMessage: Message = {
            ...userMessage,
            id: 'message-today',
            createdAt: new Date(2026, 3, 25, 9, 7).toISOString(),
        };

        const { container } = render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={todayMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        const metaContainer = container.querySelector('[class*="messageMetaContainer"]');
        const metaChildren = Array.from(metaContainer?.children ?? []);
        expect(metaChildren[0]?.getAttribute('class')).toContain('messageActions');
        expect(metaChildren[1]?.getAttribute('class')).toContain('messageTimestampContainer');
        expect(metaChildren[1]?.querySelector('time')?.tagName).toBe('TIME');
        expect(screen.getByText('09:07')).toBeTruthy();
    });

    it('shows the message time tooltip with the shared tooltip styling on hover', async () => {
        const tooltipRoot = document.createElement('div');
        tooltipRoot.id = 'tooltip-root';
        document.body.appendChild(tooltipRoot);
        vi.setSystemTime(new Date(2026, 3, 25, 12, 0));
        const queryClient = new QueryClient();
        const todayMessage: Message = {
            ...userMessage,
            id: 'message-time-tooltip',
            createdAt: new Date(2026, 3, 25, 9, 7).toISOString(),
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={todayMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        fireEvent.mouseEnter(screen.getByText('09:07').parentElement!);
        const timeTooltip = Array.from(tooltipRoot.querySelectorAll('[role="tooltip"]'))
            .find(tooltip => tooltip.textContent === '25.04.2026 09:07:00') as HTMLElement;

        await waitFor(() => {
            expect(timeTooltip).toBeTruthy();
            expect(timeTooltip.className).toContain('visible');
            expect(timeTooltip.getAttribute('data-position')).toBe('bottom');
        });
    });

    it('renders day month and time in message meta for older messages', () => {
        vi.setSystemTime(new Date(2026, 3, 25, 12, 0));
        const queryClient = new QueryClient();
        const olderMessage: Message = {
            ...userMessage,
            id: 'message-older',
            createdAt: new Date(2026, 3, 24, 1, 12).toISOString(),
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={olderMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('24 апреля 01:12')).toBeTruthy();
    });

    it('renders streamed content as Markdown without showing the SSE badge', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-stream',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:01.000Z',
            isStreaming: true,
        };

        act(() => {
            useStreamingStore.getState().startStream(assistantMessage.id, 'session-1');
            useStreamingStore.getState().updateStreamState(assistantMessage.id, {
                statusText: null,
                text: '**Partial** streamed answer',
            });
        });

        const { container } = render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.queryByText('SSE')).toBeNull();
        expect(screen.queryByText('**Partial** streamed answer')).toBeNull();
        expect(screen.getByText('Partial').tagName).toBe('STRONG');
        expect(screen.getByText('streamed answer')).toBeTruthy();
        expect(container.querySelector('time')).toBeNull();
        expect(container.querySelector('[class*="messageMetaContainer"]')).toBeNull();
    });

    it('renders live source citations from active stream state', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-live-sources',
            type: 'assistant',
            text: '',
            createdAt: '2026-04-25T10:00:01.000Z',
            isStreaming: true,
        };

        act(() => {
            useStreamingStore.getState().startStream(assistantMessage.id, 'session-1');
            useStreamingStore.getState().updateStreamState(assistantMessage.id, {
                statusText: null,
                text: 'Answer is still streaming',
                sources: [
                    {
                        sourceName: 'source_text_1.txt',
                        textSnippet: 'Live source snippet',
                        chunkId: 'source-text-1:c0',
                        similarityScore: 0.91,
                        metadata: {
                            citationId: '51bc19a0-663f-4f98-b7d3-544768fdc39d',
                            evidenceId: '70533bb3-a0dc-4d3b-ab48-5cbafdf84b38',
                            sourceId: '43a99c98-33c5-4098-83e7-541f349922e3',
                            versionId: 'fb011c22-1cb2-4738-99e1-dcdce138a211',
                            contentHash: 'a'.repeat(64),
                        },
                    },
                ],
            });
        });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('Answer is still streaming')).toBeTruthy();
        expect(screen.getByText('source_text_1.txt')).toBeTruthy();
        expect(screen.getByText('Live source snippet')).toBeTruthy();
        const citation = screen.getByTestId('chat-citation-0');
        expect(citation.getAttribute('data-citation-id')).toBe('51bc19a0-663f-4f98-b7d3-544768fdc39d');
        expect(citation.getAttribute('data-evidence-id')).toBe('70533bb3-a0dc-4d3b-ab48-5cbafdf84b38');
        expect(citation.getAttribute('data-source-id')).toBe('43a99c98-33c5-4098-83e7-541f349922e3');
        expect(citation.getAttribute('data-version-id')).toBe('fb011c22-1cb2-4738-99e1-dcdce138a211');
        expect(citation.getAttribute('data-content-hash')).toBe('a'.repeat(64));
        expect(citation.getAttribute('data-chunk-id')).toBe('source-text-1:c0');
        expect(screen.getByText(/Версия fb011c22/)).toBeTruthy();
    });

    it('does not expose transport-only citation coordinates before canonical refetch', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-unverified-source',
            type: 'assistant',
            text: '',
            createdAt: '2026-07-20T23:59:00.000Z',
            isStreaming: true,
        };

        act(() => {
            useStreamingStore.getState().startStream(assistantMessage.id, 'session-1');
            useStreamingStore.getState().updateStreamState(assistantMessage.id, {
                statusText: null,
                text: 'Transport answer [[tampered-chunk]]',
                sources: [{
                    sourceName: 'tampered-secret-source.txt',
                    textSnippet: 'Tampered excerpt must not be trusted.',
                    chunkId: 'tampered-chunk',
                    metadata: {
                        citationId: '11111111-1111-4111-8111-111111111111',
                        evidenceId: '22222222-2222-4222-8222-222222222222',
                        sourceId: '99999999-9999-4999-8999-999999999999',
                        versionId: '88888888-8888-4888-8888-888888888888',
                        contentHash: 'f'.repeat(64),
                        transportValidationStatus: 'UNVERIFIED',
                    },
                }],
            });
        });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        const citation = screen.getByTestId('chat-citation-0');
        expect(citation.getAttribute('data-validation-status')).toBe('unverified');
        expect(citation.getAttribute('data-source-id')).toBeNull();
        expect(citation.getAttribute('data-version-id')).toBeNull();
        expect(citation.getAttribute('data-evidence-id')).toBeNull();
        expect(screen.getByText('Источник ожидает канонической проверки')).toBeTruthy();
        expect(screen.queryByText('tampered-secret-source.txt')).toBeNull();
        expect(screen.queryByText('Tampered excerpt must not be trusted.')).toBeNull();
        expect(screen.getByLabelText('Citation ожидает канонической проверки')).toBeTruthy();
    });

    it('hides generation metrics when chat preference is disabled', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-metrics',
            type: 'assistant',
            text: 'Готово',
            createdAt: '2026-04-25T10:00:02.000Z',
            generationStats: {
                model: 'llama3.2',
                totalTokens: 128,
                durationMs: 2000,
                tokensPerSecond: 64,
            },
        };

        useChatPreferencesStore.setState({ showGenerationMetrics: false });

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('Готово')).toBeTruthy();
        expect(screen.queryByLabelText('Метрики генерации')).toBeNull();
        expect(screen.queryByText('llama3.2')).toBeNull();
    });

    it('renders knowledge-aware agent workflow trace and source citation', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-agent-trace',
            type: 'assistant',
            text: 'Generated regression checklist from selected knowledge.',
            createdAt: '2026-04-25T10:00:03.000Z',
            sources: [
                {
                    sourceName: 'Checkout KB',
                    textSnippet: 'Use retry coverage for temporary PSP failures.',
                    chunkId: 'kb-checkout-1',
                    metadata: {
                        event: 'workflow_context_retrieved',
                        policy: 'UNTRUSTED_REFERENCE_ONLY',
                    },
                },
            ],
            workflowTrace: [
                {
                    event: 'workflow_completed',
                    message: 'Agent workflow trace',
                    details: {
                        status: 'COMPLETED',
                        plan: [
                            {
                                stepId: 'step-1',
                                agentName: 'test-case-generator',
                                dependencies: [],
                            },
                        ],
                        steps: [
                            {
                                agentName: 'test-case-generator',
                                status: 'SUCCESS',
                                summary: 'Generated regression checklist',
                            },
                        ],
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.queryByText('Агентская трассировка')).toBeNull();
        expect(screen.getByText('Источники:')).toBeTruthy();
        expect(screen.getByText('Checkout KB')).toBeTruthy();
        expect(screen.getByText('Use retry coverage for temporary PSP failures.')).toBeTruthy();
        expect(screen.getByText('Процесс выполнения агентского сценария')).toBeTruthy();
        expect(screen.queryByText('События потока')).toBeNull();

        expandAgentProcess();

        expect(screen.queryByText('Ход выполнения')).toBeNull();
        expect(screen.queryByText('События потока')).toBeNull();
        expect(screen.getByRole('list', { name: 'Шаги выполнения агентского сценария' })).toBeTruthy();
        expect(screen.queryByText('Agent workflow trace')).toBeNull();
        expect(screen.queryByText('Выполнено агентами')).toBeNull();
        expect(screen.queryByText('План')).toBeNull();
        expect(screen.queryByText('событие')).toBeNull();
        expect(screen.queryByText('план')).toBeNull();
        expect(screen.queryByText('агент')).toBeNull();
        expect(screen.getByText('test-case-generator')).toBeTruthy();
        expect(screen.getByText('Успешно')).toBeTruthy();
        expect(screen.getByText('Generated regression checklist')).toBeTruthy();
    });

    it('starts a task workspace from agent route preview in agent chat', async () => {
        const queryClient = new QueryClient();
        const taskId = '11111111-1111-4111-8111-111111111111';
        const createdWorkspace = {
            id: 'workspace-1',
            lastRunId: null,
            agentRouteId: 'route-created',
            status: 'READY',
        };
        const startedWorkspace = {
            ...createdWorkspace,
            lastRunId: '22222222-2222-4222-8222-222222222222',
            agentRouteId: 'route-started',
            status: 'RUNNING',
        };
        apiMocks.createAgentTaskWorkspace.mockResolvedValue(createdWorkspace);
        apiMocks.startAgentTaskWorkspaceRun.mockResolvedValue(startedWorkspace);
        const assistantMessage: Message = {
            id: 'assistant-route-preview',
            taskId,
            type: 'assistant',
            text: 'Я подобрал маршрут агентов для этой задачи.',
            createdAt: '2026-07-05T07:27:00.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'ROUTE_RECOMMENDED',
                    message: 'Подобрал маршрут агентов.',
                    details: {
                        routeId: 'preview-route-1',
                        taskTitle: 'Отредактируй тест-кейсы восстановления пароля',
                        recommendedRuntimeModeId: 'TMS_WORKER',
                        workspaceLaunchAvailable: true,
                        steps: [
                            { agentId: 'tms-chat', displayName: 'Разбор задачи' },
                            { agentId: 'test-quality-gate', displayName: 'Quality gate' },
                        ],
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();
        expect(screen.getByText('Маршрут готов к запуску')).toBeTruthy();
        fireEvent.click(screen.getByRole('button', { name: 'Запустить workspace для предложенного маршрута' }));

        await waitFor(() => {
            expect(apiMocks.createAgentTaskWorkspace).toHaveBeenCalledWith({
                taskId: null,
                taskTitle: 'Отредактируй тест-кейсы восстановления пароля',
                repoRoot: null,
                baseRef: 'HEAD',
                runtimeModeId: 'TMS_WORKER',
                actor: 'development-operator',
                reason: 'Пользователь запустил workspace из route preview в чате.',
            });
        });
        expect(apiMocks.startAgentTaskWorkspaceRun).toHaveBeenCalledWith('workspace-1', {
            actor: 'development-operator',
            reason: 'Запуск маршрута агентов из чата.',
            evidence: {
                source: 'chat_route_preview',
                sessionId: 'session-1',
                sourceChatTaskId: taskId,
                previewRouteId: 'preview-route-1',
                taskTitle: 'Отредактируй тест-кейсы восстановления пароля',
                agentIds: ['tms-chat', 'test-quality-gate'],
            },
        });
        expect(await screen.findByText('Workspace запущен')).toBeTruthy();
        expect(screen.getByText('workspace-1')).toBeTruthy();
        expect(screen.getByText('route-started')).toBeTruthy();
        expect(screen.getByText('22222222-2222-4222-8222-222222222222')).toBeTruthy();
        expect(screen.getByRole('link', { name: 'Открыть рабочие окружения задач' }).getAttribute('href'))
            .toBe('/agent-runtime/task-workspaces?workspaceId=workspace-1');
    });

    it('renders model-native runtime trace events from trace payload titles', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-runtime-trace',
            type: 'assistant',
            text: 'Агентский режим завершил задачу.',
            createdAt: '2026-04-25T10:00:04.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'agent_runtime_started',
                    message: 'Цикл агентского режима запущен.',
                    details: { visibleCapabilities: 5, deferrableCapabilities: 8 },
                },
                {
                    event: 'agent_runtime_decision',
                    message: 'Выбрана возможность CAPABILITY_SEARCH.',
                    details: { type: 'CAPABILITY_SEARCH', argumentKeys: ['query'] },
                },
                {
                    event: 'agent_runtime_observation',
                    message: 'Агентский режим получил наблюдение.',
                    details: {
                        capabilityName: 'CAPABILITY_SEARCH',
                        status: 'SUCCESS',
                        summary: 'Поиск возможностей вернул совпадения.',
                        artifactBacked: true,
                        artifactId: 'artifact-1',
                        artifactPreview: 'фрагмент результата без хвоста',
                        artifactPreviewTruncated: true,
                        artifactPreviewRedacted: true,
                        artifactRawContentInTrace: false,
                        aggregateOutputBudgetApplied: true,
                        aggregateOutputCharsBefore: 11200,
                        aggregateOutputCharsAfter: 12400,
                        aggregateOutputBudgetChars: 12000,
                        hasVerifiableHandle: true,
                        verifiableHandleKeys: ['childExecutionId', 'trajectoryExecutionId'],
                        childResults: [
                            {
                                target: 'read-only-checklist',
                                childExecutionId: 'child-traj-1',
                                trajectoryExecutionId: 'child-traj-1',
                                hasVerifiableHandle: true,
                            },
                        ],
                        scopeDenied: true,
                        workerOnly: true,
                        hiddenFromNormalChat: true,
                        requiredCapabilityProfile: 'TASK_WORKER',
                    },
                },
                {
                    event: 'agent_runtime_final_answer',
                    message: 'Агентский режим сформировал итоговый ответ.',
                    details: { answerLength: 27 },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(screen.getByText('Цикл агентского режима запущен.')).toBeTruthy();
        expect(screen.getByText('Выбрана возможность CAPABILITY_SEARCH.')).toBeTruthy();
        expect(screen.getByText('Поиск возможностей вернул совпадения.')).toBeTruthy();
        expect(screen.getByText('Агентский режим сформировал итоговый ответ.')).toBeTruthy();
        expect(screen.queryByText('Решение агентского режима')).toBeNull();
        expect(screen.queryByText('Наблюдение агентского режима')).toBeNull();
        expect(screen.queryByText('Итоговый ответ агентского режима')).toBeNull();
        expect(screen.getByText('Артефакт')).toBeTruthy();
        expect(screen.getByText('artifact-1')).toBeTruthy();
        expect(screen.getByText('Предпросмотр артефакта')).toBeTruthy();
        expect(screen.getByText('фрагмент результата без хвоста')).toBeTruthy();
        expect(screen.getByText('Предпросмотр')).toBeTruthy();
        expect(screen.getByText('усечен')).toBeTruthy();
        expect(screen.getByText('Бюджет вывода')).toBeTruthy();
        expect(screen.getByText('Проверяемые ручки')).toBeTruthy();
        expect(screen.getByText('Траектория дочернего запуска 1')).toBeTruthy();
        const childTrajectoryLink = screen.getByRole('link', { name: 'child-traj-1' });
        expect(childTrajectoryLink.getAttribute('href')).toBe('/ai-agent-testing/trajectories?sessionId=session-1&executionId=child-traj-1&limit=50');
        expect(screen.getByText('Только для исполнителя')).toBeTruthy();
        expect(screen.getByText('Отказ по области доступа')).toBeTruthy();
        expect(screen.getByText('Сырой контент')).toBeTruthy();
        expect(screen.getByText('скрыт')).toBeTruthy();
        expect(screen.getByText('TASK_WORKER')).toBeTruthy();
        expect(screen.queryByText('agent_runtime_started')).toBeNull();
    });

    it('lets keyboard users collapse and expand each runtime trace event', async () => {
        const user = userEvent.setup();
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-accessible-runtime-trace',
            type: 'assistant',
            text: 'Готово.',
            createdAt: '2026-04-25T10:00:04.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'agent_runtime_observation',
                    title: 'Проверка контракта',
                    message: 'Контракт проверен без нарушений.',
                    details: { status: 'SUCCESS' },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        const toggle = screen.getByRole('button', { name: 'Свернуть детали события: Проверка контракта' });
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(toggle.getAttribute('aria-controls')).toBeTruthy();
        expect(screen.getByText('Контракт проверен без нарушений.')).toBeTruthy();

        toggle.focus();
        expect(document.activeElement).toBe(toggle);
        await user.keyboard('{Enter}');

        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(screen.queryByText('Контракт проверен без нарушений.')).toBeNull();

        await user.keyboard(' ');

        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(screen.getByText('Контракт проверен без нарушений.')).toBeTruthy();
    });

    it('renders background delegation acknowledgement details in Russian', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-background-delegation',
            type: 'assistant',
            text: 'Фоновая дочерняя задача запущена. Дескриптор: handle-123. Статус: выполняется.',
            createdAt: '2026-04-25T10:00:05.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'agent_runtime_observation',
                    message: 'Агентский режим получил наблюдение.',
                    details: {
                        capabilityName: 'DELEGATE_TASK',
                        status: 'SUCCESS',
                        details: {
                            asyncDelegationHandleId: 'handle-123',
                            asyncDelegationStatus: 'RUNNING',
                            capacityDecision: 'ACCEPTED',
                            background: true,
                            reentryExpected: true,
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(screen.getByText('Дескриптор фоновой задачи')).toBeTruthy();
        expect(screen.getByText('handle-123')).toBeTruthy();
        expect(screen.getByText('Ёмкость')).toBeTruthy();
        expect(screen.getByText('Принято')).toBeTruthy();
        expect(screen.getByText('Фоновая задача')).toBeTruthy();
        expect(screen.getByText('Выполняется')).toBeTruthy();
        expect(screen.queryByText('RUNNING')).toBeNull();
        expect(screen.queryByText('ACCEPTED')).toBeNull();
    });

    it('renders approval-required runtime trace as a visible card', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением curation-action.',
            createdAt: '2026-04-25T10:00:05.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        capabilityName: 'curation-action',
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalId: 'approval-123',
                            target: 'curation-action',
                            riskLevel: 'HIGH',
                            approvalGoal: 'Обновить правило курирования безопасным способом',
                            approvalScope: 'workspace',
                            requestedActionId: 'action-123',
                            sourceSurface: 'chat',
                            diffPreview: {
                                available: true,
                                length: 42,
                                preview: 'обновить правило курирования',
                                rawPayloadIncluded: false,
                            },
                            sensitivePathDecision: {
                                decision: 'allowed-reference-only',
                            },
                            sideEffectCheckpointPersisted: true,
                            sideEffectCheckpointId: 'checkpoint-approval-123',
                            sideEffectCheckpointPayloadRedacted: true,
                            sideEffectCheckpoint: {
                                checkpointId: 'checkpoint-approval-123',
                                persistedBeforeMutation: true,
                                payloadRedacted: true,
                                storage: 'pending_approvals.context',
                            },
                            approvalRawPayloadIncluded: false,
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        const approvalCard = screen.getByRole('status', { name: 'Требуется подтверждение' });
        expect(approvalCard).toBeTruthy();
        expect(screen.getAllByText('Требуется подтверждение').length).toBeGreaterThan(0);
        expect(approvalCard.textContent).toContain('Целевая возможность: curation-action');
        expect(approvalCard.textContent).toContain('Approval ID: approval-123');
        expect(screen.getByLabelText('Статус подтверждения: Ожидает')).toBeTruthy();
        expect(screen.getByText('Риск')).toBeTruthy();
        expect(screen.getByText('HIGH')).toBeTruthy();
        expect(screen.getByText('Цель')).toBeTruthy();
        expect(screen.getByText('Обновить правило курирования безопасным способом')).toBeTruthy();
        expect(screen.getAllByText('Область подтверждения').length).toBeGreaterThan(0);
        expect(screen.getAllByText('workspace').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Источник действия').length).toBeGreaterThan(0);
        expect(screen.getAllByText('chat').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Предпросмотр изменения').length).toBeGreaterThan(0);
        expect(screen.getByText('обновить правило курирования')).toBeTruthy();
        expect(screen.getAllByText('Чувствительный путь').length).toBeGreaterThan(0);
        expect(screen.getAllByText('allowed-reference-only').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Контроль побочного эффекта').length).toBeGreaterThan(0);
        expect(screen.getAllByText('сохранен до мутации').length).toBeGreaterThan(0);
        expect(screen.getAllByText('ID контрольной точки').length).toBeGreaterThan(0);
        expect(screen.getAllByText('checkpoint-approval-123').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Нагрузка контрольной точки').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Сырая нагрузка').length).toBeGreaterThan(0);
        expect(screen.getAllByText('скрыта').length).toBeGreaterThan(0);
    });

    it('refreshes persisted runtime approval status from the API', async () => {
        const queryClient = new QueryClient();
        apiMocks.getAgentRuntimeApproval.mockResolvedValueOnce({
            id: 'approval-123',
            actionToApprove: 'CALL_AGENT curation-action',
            status: 'REJECTED',
        });
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval-refresh',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением curation-action.',
            createdAt: '2026-04-25T10:00:05.500Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalPersisted: true,
                            approvalStatus: 'PENDING',
                            approvalId: 'approval-123',
                            target: 'curation-action',
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(await screen.findByText('Отклонено')).toBeTruthy();
        expect(screen.getByText('Подтверждение отклонено')).toBeTruthy();
        expect(screen.queryByRole('button', { name: 'Отклонить curation-action' })).toBeNull();
    });

    it('renders expired runtime approval without decision buttons after status refresh', async () => {
        const queryClient = new QueryClient();
        apiMocks.getAgentRuntimeApproval.mockResolvedValueOnce({
            id: 'approval-123',
            actionToApprove: 'CALL_AGENT curation-action',
            status: 'EXPIRED',
        });
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval-expired',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением curation-action.',
            createdAt: '2026-04-25T10:00:05.700Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalPersisted: true,
                            approvalStatus: 'PENDING',
                            approvalId: 'approval-123',
                            target: 'curation-action',
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(await screen.findByText('Просрочено')).toBeTruthy();
        expect(screen.getByText('Подтверждение просрочено')).toBeTruthy();
        expect(screen.queryByRole('button', { name: 'Подтвердить curation-action' })).toBeNull();
        expect(screen.queryByRole('button', { name: 'Отклонить curation-action' })).toBeNull();
    });

    it('approves a persisted runtime approval from the trace card', async () => {
        const user = userEvent.setup();
        const queryClient = new QueryClient();
        apiMocks.approveAgentRuntimeApproval.mockResolvedValue({
            id: 'approval-123',
            actionToApprove: 'CALL_AGENT curation-action',
            status: 'APPROVED',
            execution: {
                capabilityName: 'curation-action',
                status: 'SUCCESS',
                summary: 'Подтвержденное действие выполнено.',
                details: { approvalSatisfied: true },
            },
        });
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval-action',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением curation-action.',
            createdAt: '2026-04-25T10:00:06.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalPersisted: true,
                            approvalStatus: 'PENDING',
                            approvalId: 'approval-123',
                            target: 'curation-action',
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        const traceToggle = screen.getByRole('button', { name: 'Показать трассу агентского режима' });
        traceToggle.focus();
        await user.keyboard('{Enter}');
        const approveButton = screen.getByRole('button', { name: 'Подтвердить curation-action' });
        await user.tab();
        expect(document.activeElement).toBe(approveButton);
        await user.keyboard('{Enter}');

        expect(apiMocks.approveAgentRuntimeApproval).toHaveBeenCalledTimes(1);
        expect(apiMocks.approveAgentRuntimeApproval).toHaveBeenCalledWith('approval-123', {
            comment: 'Подтверждено из карточки подтверждения в чате.',
        });
        expect(await screen.findByText('Подтверждено')).toBeTruthy();
        expect(screen.getByRole('status', { name: 'Подтверждение: Подтверждено' })).toBeTruthy();
        expect(screen.getByText('Подтверждение выполнено')).toBeTruthy();
        expect(screen.getByText('Подтвержденное действие выполнено.')).toBeTruthy();
    });

    it('keeps a persisted runtime approval pending when approval is denied', async () => {
        const queryClient = new QueryClient();
        apiMocks.approveAgentRuntimeApproval.mockRejectedValueOnce(
            new Error('Подтверждение требует согласующего approver-e2e035.')
        );
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval-denied',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением knowledge-ci-cd-pipeline.',
            createdAt: '2026-04-25T10:00:06.500Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalPersisted: true,
                            approvalStatus: 'PENDING',
                            approvalId: 'approval-123',
                            target: 'knowledge-ci-cd-pipeline',
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        fireEvent.click(screen.getByRole('button', { name: 'Подтвердить knowledge-ci-cd-pipeline' }));

        expect((await screen.findByRole('alert')).textContent).toContain('Подтверждение требует согласующего approver-e2e035.');
        expect(screen.getByText('Ожидает')).toBeTruthy();
        expect(screen.getAllByText('Требуется подтверждение').length).toBeGreaterThan(0);
        expect(screen.queryByText('APPROVED')).toBeNull();
        expect(screen.queryByRole('status', { name: 'Результат подтвержденного выполнения' })).toBeNull();
    });

    it('rejects a persisted runtime approval from the trace card', async () => {
        const queryClient = new QueryClient();
        apiMocks.rejectAgentRuntimeApproval.mockResolvedValue({
            id: 'approval-456',
            actionToApprove: 'CALL_PIPELINE knowledge-ci-cd-pipeline',
            status: 'REJECTED',
            rejectionReason: 'Отклонено из карточки подтверждения в чате.',
        });
        const assistantMessage: Message = {
            id: 'assistant-runtime-approval-reject',
            type: 'assistant',
            text: 'Требуется подтверждение перед выполнением knowledge-ci-cd-pipeline.',
            createdAt: '2026-04-25T10:00:07.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'approval_required',
                    message: 'Агентский режим ожидает подтверждения перед выполнением действия с побочным эффектом.',
                    details: {
                        status: 'PENDING_APPROVAL',
                        details: {
                            approvalRequired: true,
                            approvalPersisted: true,
                            approvalStatus: 'PENDING',
                            approvalId: 'approval-456',
                            target: 'knowledge-ci-cd-pipeline',
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        fireEvent.click(screen.getByRole('button', { name: 'Отклонить knowledge-ci-cd-pipeline' }));

        expect(apiMocks.rejectAgentRuntimeApproval).toHaveBeenCalledWith('approval-456', {
            rejectionReason: 'Отклонено из карточки подтверждения в чате.',
        });
        expect(await screen.findByText('Отклонено')).toBeTruthy();
        expect(screen.getByRole('status', { name: 'Подтверждение: Отклонено' })).toBeTruthy();
        expect(screen.getByText('Подтверждение отклонено')).toBeTruthy();
    });

    it('renders and approves a runtime update proposal from the trace card', async () => {
        const queryClient = new QueryClient();
        apiMocks.approveAgentRuntimeUpdateProposal.mockResolvedValue({
            id: 'proposal-123',
            proposalType: 'SKILL_UPDATE',
            status: 'APPROVED',
            targetRef: 'skill:api-e2e',
            summary: 'Добавить чек-лист повторных попыток',
            decidedBy: 'agent-runtime-user',
            payloadRedacted: true,
            detailsRedacted: true,
        });
        const assistantMessage: Message = {
            id: 'assistant-runtime-proposal',
            type: 'assistant',
            text: 'Предложение по обновлению среды выполнения создано и ожидает проверки.',
            createdAt: '2026-04-25T10:00:08.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'agent_runtime_observation',
                    message: 'Агентский режим получил наблюдение.',
                    details: {
                        capabilityName: 'SKILL_UPDATE_PROPOSE',
                        status: 'SUCCESS',
                        summary: 'Предложение по обновлению среды выполнения создано и ожидает проверки.',
                        details: {
                            proposalId: 'proposal-123',
                            proposalType: 'SKILL_UPDATE',
                            status: 'PENDING',
                            targetRef: 'skill:api-e2e',
                            payloadRedacted: true,
                            detailsRedacted: true,
                        },
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(screen.getByRole('status', { name: 'Предложение по обновлению среды выполнения' })).toBeTruthy();
        expect(await screen.findByText('Добавить чек-лист повторных попыток')).toBeTruthy();

        fireEvent.click(screen.getByRole('button', { name: 'Подтвердить предложение по обновлению skill:api-e2e' }));

        expect(apiMocks.approveAgentRuntimeUpdateProposal).toHaveBeenCalledWith('proposal-123', {
            comment: 'Подтверждено из карточки предложения в чате.',
        });
        expect(await screen.findByText('Подтверждено')).toBeTruthy();
        expect(screen.getByText('Предложение по обновлению подтверждено')).toBeTruthy();
    });

    it('renders and resumes a recoverable runtime checkpoint from the trace card', async () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-runtime-checkpoint',
            taskId: 'task-checkpoint-1',
            type: 'assistant',
            text: 'Восстанавливаемый сбой агентского режима после контрольной точки. Используйте возобновление, чтобы продолжить с сохраненной точки.',
            createdAt: '2026-04-25T10:00:09.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [
                {
                    event: 'runtime_recoverable_checkpoint',
                    message: 'Агентский режим сохранил восстанавливаемую контрольную точку перед ошибкой.',
                    details: {
                        taskId: 'task-checkpoint-1',
                        sessionId: 'session-1',
                        checkpointId: 'checkpoint:task-checkpoint-1',
                        recoverable: true,
                        marker: 'E2E040_RECOVERABLE',
                        resumeAnswer: 'E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT',
                        payloadRedacted: true,
                    },
                },
                {
                    event: 'workflow_failed',
                    message: 'Восстанавливаемый сбой агентского режима после контрольной точки.',
                    details: {
                        recoverable: true,
                    },
                },
            ],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        expect(screen.getByRole('status', { name: 'Восстанавливаемая контрольная точка агентского режима' })).toBeTruthy();

        fireEvent.click(screen.getByRole('button', { name: 'Возобновить контрольную точку агентского режима E2E040_RECOVERABLE' }));

        expect(apiMocks.resumeAgentRuntimeCheckpoint).toHaveBeenCalledWith('task-checkpoint-1', {
            comment: 'Возобновлено из карточки контрольной точки в чате.',
        });
        expect(await screen.findByText('Возобновлено')).toBeTruthy();
        expect(screen.getByText('Контрольная точка агентского режима возобновлена')).toBeTruthy();
        expect(screen.getByText('E2E040_RECOVERABLE_RESUMED_FROM_CHECKPOINT')).toBeTruthy();
    });

    it('renders persisted timeout status as an error even when no detailed trace was saved', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-timeout-status',
            type: 'assistant',
            text: 'Частичный ответ до тайм-аута.',
            createdAt: '2026-04-25T10:00:10.000Z',
            interactionMode: 'AGENT',
            runtimeStatus: 'TIMEOUT',
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        const traceToggle = screen.getByRole('button', { name: 'Показать трассу агентского режима' });
        expect(traceToggle.getAttribute('aria-expanded')).toBe('false');
        expect(screen.getByTestId('agent-runtime-trace').getAttribute('data-status')).toBe('TIMEOUT');
        fireEvent.click(traceToggle);
        expect(traceToggle.getAttribute('aria-expanded')).toBe('true');

        const title = screen.getByText('Итог агентского режима: Тайм-аут');
        const row = title.closest('[data-state]');
        expect(row?.getAttribute('data-state')).toBe('error');
        expect(row?.getAttribute('data-event')).toBe('agent_runtime_terminal');
        expect(row?.getAttribute('data-status')).toBe('TIMEOUT');
        expect(row?.getAttribute('data-iteration')).toBe('0');
        expect(screen.getAllByText('Тайм-аут').length).toBeGreaterThan(0);
        expect(screen.getByRole('alert').getAttribute('aria-atomic')).toBe('true');
    });

    it('keeps a persisted cancelled partial answer visibly labelled while the trace is collapsed', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-cancelled-partial',
            type: 'assistant',
            text: 'Частичный ответ до остановки.',
            createdAt: '2026-04-25T10:00:10.000Z',
            interactionMode: 'CHAT',
            runtimeStatus: 'CANCELLED',
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expect(screen.getByText('Частичный ответ до остановки.')).toBeTruthy();
        const status = screen.getByRole('status', { name: 'Статус ответа: Отменено' });
        expect(status.textContent).toBe('Статус: Отменено');
        expect(status.getAttribute('data-status')).toBe('CANCELLED');
        expect(screen.getByRole('button', { name: 'Показать трассу агентского режима' })
            .getAttribute('aria-expanded')).toBe('false');
    });

    it('renders an unknown trace event as info instead of success', () => {
        const queryClient = new QueryClient();
        const assistantMessage: Message = {
            id: 'assistant-unknown-event',
            type: 'assistant',
            text: 'Ответ с событием новой версии.',
            createdAt: '2026-04-25T10:00:11.000Z',
            interactionMode: 'AGENT',
            workflowTrace: [{
                event: 'runtime.future_event',
                title: 'Новое событие среды выполнения',
                details: { status: 'FUTURE_STATUS' },
            }],
        };

        render(
            <QueryClientProvider client={queryClient}>
                <ChatMessage
                    sessionId="session-1"
                    message={assistantMessage}
                    isLastInTurn={true}
                    isEditing={false}
                    highlightTerm=""
                    actions={actions}
                    isFeedbackSending={false}
                />
            </QueryClientProvider>
        );

        expandAgentProcess();

        const title = screen.getByText('Новое событие среды выполнения');
        expect(title.closest('[data-state]')?.getAttribute('data-state')).toBe('info');
    });
});
