import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { CSSProperties, KeyboardEvent as ReactKeyboardEvent, MouseEvent as ReactMouseEvent, PointerEvent as ReactPointerEvent } from 'react';
import { CornerDownLeft, Square, Plus, Loader2, Bot, Book, X, FileText, AtSign, Library, Check, MessageCircle } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import { ScrollOverlay } from '@/components/scroll';
import { useClickOutside } from '@/hooks/useClickOutside';
import { ChatAgentMention, ChatInteractionMode, OllamaModel, PromptUsage } from '@/types';
import { PromptVariableDialog } from './PromptVariableDialog';
import { PromptPickerMenu } from './PromptPickerMenu';
import styles from './ChatInput.module.css';

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode?: ChatInteractionMode, agentMentions?: ChatAgentMention[]) => void;
    onStopGenerating: () => void;
    onUpload: (file: File) => void;
    isLoading: boolean;
    isUploading: boolean;
    selectedFileIds: Set<string>;
    onClearSelection: () => void;
    layoutMode: 'full' | 'centered';
}

const MODEL_SELECTION_STORAGE_KEY = 'chat.selectedModelName';
const CHAT_INPUT_PLACEHOLDER = 'Спросите что угодно или введите @, чтобы добавить контекст';
const INPUT_RESIZE_HANDLE_LABEL = 'Изменить высоту поля ввода';
const INPUT_RESIZE_MIN_HEIGHT = 84;
const INPUT_RESIZE_SCROLLABLE_MIN_HEIGHT = 90;
const INPUT_RESIZE_DESKTOP_MAX_HEIGHT = 720;
const INPUT_RESIZE_MOBILE_MAX_HEIGHT = 520;
const INPUT_RESIZE_KEY_STEP = 24;
const INPUT_RESIZE_HANDLE_HEIGHT = 12;
const INPUT_RESIZE_MAX_TOGGLE_TOLERANCE = 2;
const INPUT_RESIZE_REPEAT_HANDLE_TIMEOUT_MS = 2500;
const INPUT_RESIZE_REPEAT_HANDLE_POINTER_TOLERANCE = 18;

interface InputResizeState {
    pointerId: number;
    startY: number;
    startHeight: number;
}

interface InputResizeRepeatHandle {
    top: number;
    left: number;
    width: number;
}

interface ModelOption {
    value: string;
    label: string;
    description: string;
}

const AUTO_MODEL_OPTION: ModelOption = {
    value: '',
    label: 'Авто',
    description: 'Системная модель по умолчанию',
};

const pluralRu = (count: number, one: string, few: string, many: string) => {
    const abs = Math.abs(count);
    const mod10 = abs % 10;
    const mod100 = abs % 100;
    if (mod10 === 1 && mod100 !== 11) {
        return one;
    }
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
        return few;
    }
    return many;
};

const countLabel = (count: number, one: string, few: string, many: string) =>
    `${count} ${pluralRu(count, one, few, many)}`;

const EMBEDDING_MODEL_FAMILY_HINTS = new Set(['bert', 'nomic-bert', 'sentence-transformers']);
const EMBEDDING_MODEL_NAME_HINTS = ['embed', 'embedding', 'mxbai', 'nomic-embed', 'bge', 'all-minilm'];

const isChatCapableModel = (model: OllamaModel): boolean => {
    const families = [
        model.details?.family,
        ...(model.details?.families ?? []),
    ]
        .filter((family): family is string => Boolean(family))
        .map((family) => family.toLowerCase());
    const modelName = (model.name || model.model || '').toLowerCase();

    if (families.some((family) => EMBEDDING_MODEL_FAMILY_HINTS.has(family))) {
        return false;
    }

    return !EMBEDDING_MODEL_NAME_HINTS.some((hint) => modelName.includes(hint));
};

const formatModelDescription = (model: OllamaModel): string => {
    const details = model.details;
    return [
        details?.parameter_size,
        details?.quantization_level,
        details?.family,
    ].filter(Boolean).join(' · ') || 'Локальная модель';
};

const readStoredModelName = (): string => {
    if (typeof window === 'undefined') {
        return '';
    }
    return window.localStorage.getItem(MODEL_SELECTION_STORAGE_KEY) ?? '';
};

const clampNumber = (value: number, min: number, max: number): number => {
    return Math.min(Math.max(value, min), max);
};

const getInputResizeBounds = (minHeight = INPUT_RESIZE_MIN_HEIGHT) => {
    if (typeof window === 'undefined') {
        return {
            minHeight,
            maxHeight: INPUT_RESIZE_DESKTOP_MAX_HEIGHT,
        };
    }

    const isMobileViewport = window.innerWidth <= 720;
    const viewportMaxHeight = window.innerHeight * (isMobileViewport ? 0.68 : 0.78);
    const absoluteMaxHeight = isMobileViewport ? INPUT_RESIZE_MOBILE_MAX_HEIGHT : INPUT_RESIZE_DESKTOP_MAX_HEIGHT;

    return {
        minHeight,
        maxHeight: Math.max(minHeight, Math.min(viewportMaxHeight, absoluteMaxHeight)),
    };
};

const getPointerClientY = (event: ReactPointerEvent<HTMLDivElement>): number => {
    return Number.isFinite(event.clientY) ? event.clientY : 0;
};

export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        selectedFileIds, onClearSelection, layoutMode
    } = props;

    const modelSelectorRef = useRef<HTMLDivElement>(null);
    const inputWrapperRef = useRef<HTMLDivElement>(null);
    const editableScrollAreaRef = useRef<HTMLDivElement>(null);
    const inputResizeStateRef = useRef<InputResizeState | null>(null);
    const inputResizeIsMaximizedRef = useRef(false);
    const inputResizeRepeatHandleTimeoutRef = useRef<ReturnType<typeof window.setTimeout> | null>(null);
    const [selectedModelName, setSelectedModelName] = useState(readStoredModelName);
    const [isModelMenuOpen, setIsModelMenuOpen] = useState(false);
    const [hasScrollableInput, setHasScrollableInput] = useState(false);
    const [manualInputHeight, setManualInputHeight] = useState<number | null>(null);
    const [isResizingInput, setIsResizingInput] = useState(false);
    const [inputResizeRepeatHandle, setInputResizeRepeatHandle] = useState<InputResizeRepeatHandle | null>(null);
    const { data: models = [], isLoading: isModelsLoading, isError: isModelsError } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
        staleTime: 30_000,
    });
    const filesQueryKey = useMemo(() => ['files', 0, 20, { id: 'createdAt', desc: true }, ''] as const, []);
    const { data: filesData } = useQuery({
        queryKey: filesQueryKey,
        queryFn: () => api.getFiles({ page: 0, size: 20, sort: 'createdAt', direction: 'DESC', query: '' }),
        staleTime: 30_000,
    });
    const attachedFiles = (filesData?.content || []).filter(f => selectedFileIds.has(f.id));
    const chatModels = useMemo(() => models.filter(isChatCapableModel), [models]);
    const modelOptions = useMemo<ModelOption[]>(() => [
        AUTO_MODEL_OPTION,
        ...chatModels.map((model) => ({
            value: model.name,
            label: model.name,
            description: formatModelDescription(model),
        })),
    ], [chatModels]);
    const selectedModel = modelOptions.find((option) => option.value === selectedModelName) ?? AUTO_MODEL_OPTION;
    const inputResizeMinHeight = hasScrollableInput ? INPUT_RESIZE_SCROLLABLE_MIN_HEIGHT : INPUT_RESIZE_MIN_HEIGHT;
    const {
        editorRef, fileInputRef, inputLength, agentMentionCount, knowledgeMentionCount, promptUsageCount,
        queryLimit, isOverLimit, isSendDisabled, sendDisabledReason, isStreaming,
        interactionMode, toggleInteractionMode,
        handleAttachClick, handleInput, handlePaste, handleKeyDown, submitMessage,
        mentionState, knowledgeState, promptState, openAgentMenu, openKnowledgeMenu,
        openPromptMenu, promptDialog, closePromptDialog, renderPendingPrompt
    } = useChatInput({
        onSendMessage,
        onUpload,
        onClearSelection,
        selectedFileIds,
        isLoading,
        isUploading,
        selectedModelName: selectedModel.value,
    });
    const showCharacterCount = inputLength > queryLimit * 0.8 || isOverLimit;
    const hasContextPills = attachedFiles.length > 0 || agentMentionCount > 0 || knowledgeMentionCount > 0 || promptUsageCount > 0;
    const promptDialogApplyLabel = promptState.insertMode === 'send'
        ? 'Отправить'
        : promptState.insertMode === 'replace'
            ? 'Заменить'
            : 'Вставить';
    const composerStatus = sendDisabledReason === 'uploading'
        ? 'Файл загружается'
        : sendDisabledReason === 'loading'
            ? 'Идет генерация'
            : sendDisabledReason === 'overLimit'
                ? 'Сократите запрос'
                : sendDisabledReason === 'incompleteAgentCommand'
                    ? 'Выберите агента'
                : null;
    const submitTooltipContent = isStreaming
        ? 'Остановить генерацию'
        : sendDisabledReason === 'uploading'
            ? 'Дождитесь окончания загрузки файла'
            : sendDisabledReason === 'overLimit'
                ? `Запрос длиннее ${queryLimit} символов`
                : sendDisabledReason === 'incompleteAgentCommand'
                    ? 'Выберите агента или введите команду'
                : sendDisabledReason === 'empty'
                    ? 'Введите запрос или добавьте контекст'
                    : (
                        <div className={styles.submitTooltip}>
                            <span>Отправить запрос (Enter)</span>
                            <span>Новая строка (Shift + Enter)</span>
                        </div>
                    );
    const inputWrapperClassName = [
        styles.inputWrapper,
        styles.inputWrapperResizable,
        hasScrollableInput ? styles.inputWrapperScrollable : '',
        manualInputHeight !== null ? styles.inputWrapperResized : '',
        isResizingInput ? styles.inputWrapperResizing : '',
    ].filter(Boolean).join(' ');
    const editableScrollAreaClassName = [
        styles.editableScrollArea,
        manualInputHeight !== null ? styles.editableScrollAreaResized : '',
    ].filter(Boolean).join(' ');
    const editableAreaClassName = [
        styles.editableArea,
    ].filter(Boolean).join(' ');
    const inputWrapperStyle = manualInputHeight === null
        ? undefined
        : ({ '--composer-resized-height': `${manualInputHeight}px` } as CSSProperties);
    const inputResizeRepeatHandleStyle = inputResizeRepeatHandle === null
        ? undefined
        : ({
            top: `${inputResizeRepeatHandle.top}px`,
            left: `${inputResizeRepeatHandle.left}px`,
            width: `${inputResizeRepeatHandle.width}px`,
        } as CSSProperties);

    useClickOutside(modelSelectorRef, () => setIsModelMenuOpen(false));

    useEffect(() => {
        if (!isModelMenuOpen) {
            return undefined;
        }

        const handleKeyDown = (event: globalThis.KeyboardEvent) => {
            if (event.key === 'Escape') {
                event.preventDefault();
                setIsModelMenuOpen(false);
                editorRef.current?.focus();
            }
        };

        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, [editorRef, isModelMenuOpen]);

    useEffect(() => {
        if (isModelsLoading || isModelsError || !selectedModelName) {
            return;
        }

        const isSelectedModelAvailable = chatModels.some((model) => model.name === selectedModelName);
        if (isSelectedModelAvailable) {
            return;
        }

        setSelectedModelName('');
        if (typeof window !== 'undefined') {
            window.localStorage.removeItem(MODEL_SELECTION_STORAGE_KEY);
        }
    }, [chatModels, isModelsError, isModelsLoading, selectedModelName]);

    const selectModel = useCallback((modelName: string) => {
        setSelectedModelName(modelName);
        if (typeof window !== 'undefined') {
            if (modelName) {
                window.localStorage.setItem(MODEL_SELECTION_STORAGE_KEY, modelName);
            } else {
                window.localStorage.removeItem(MODEL_SELECTION_STORAGE_KEY);
            }
        }
        setIsModelMenuOpen(false);
        editorRef.current?.focus();
    }, [editorRef]);

    useEffect(() => {
        editorRef.current?.focus();
    }, [editorRef]);

    const syncScrollableInputState = useCallback(() => {
        const scrollArea = editableScrollAreaRef.current;
        const hasOverflow = scrollArea
            ? scrollArea.scrollHeight - scrollArea.clientHeight > 1
            : false;

        setHasScrollableInput(previous => previous === hasOverflow ? previous : hasOverflow);
    }, []);

    const syncResizableInputState = useCallback(() => {
        syncScrollableInputState();
    }, [syncScrollableInputState]);

    useEffect(() => {
        const scrollArea = editableScrollAreaRef.current;
        const editor = editorRef.current;

        if (!scrollArea) {
            syncScrollableInputState();
            return undefined;
        }

        const scheduleSync = () => {
            window.setTimeout(syncScrollableInputState, 0);
        };

        syncScrollableInputState();

        const mutationObserver = editor ? new MutationObserver(scheduleSync) : null;
        mutationObserver?.observe(editor, { childList: true, subtree: true, characterData: true });

        if (typeof ResizeObserver === 'undefined') {
            window.addEventListener('resize', scheduleSync);

            return () => {
                window.removeEventListener('resize', scheduleSync);
                mutationObserver?.disconnect();
            };
        }

        const resizeObserver = new ResizeObserver(scheduleSync);
        resizeObserver.observe(scrollArea);
        if (editor) {
            resizeObserver.observe(editor);
        }
        window.addEventListener('resize', scheduleSync);

        return () => {
            resizeObserver.disconnect();
            mutationObserver?.disconnect();
            window.removeEventListener('resize', scheduleSync);
        };
    }, [editorRef, syncScrollableInputState]);

    useEffect(() => {
        syncScrollableInputState();
    }, [manualInputHeight, syncScrollableInputState]);

    useEffect(() => {
        if (manualInputHeight !== null && manualInputHeight < inputResizeMinHeight) {
            setManualInputHeight(inputResizeMinHeight);
        }
    }, [inputResizeMinHeight, manualInputHeight]);

    useEffect(() => {
        syncResizableInputState();
    }, [agentMentionCount, inputLength, knowledgeMentionCount, promptUsageCount, selectedFileIds.size, syncResizableInputState]);

    const syncResizableInputStateSoon = useCallback(() => {
        syncResizableInputState();
        window.setTimeout(syncResizableInputState, 0);
    }, [syncResizableInputState]);

    const handleEditorInput = useCallback(() => {
        handleInput();
        syncResizableInputStateSoon();
    }, [handleInput, syncResizableInputStateSoon]);

    const handleEditorPaste = useCallback((event: Parameters<typeof handlePaste>[0]) => {
        handlePaste(event);
        syncResizableInputStateSoon();
    }, [handlePaste, syncResizableInputStateSoon]);

    const handleEditorKeyDown = useCallback((event: Parameters<typeof handleKeyDown>[0]) => {
        handleKeyDown(event);
        syncResizableInputStateSoon();
    }, [handleKeyDown, syncResizableInputStateSoon]);

    const resizeInputToHeight = useCallback((height: number) => {
        const { minHeight, maxHeight } = getInputResizeBounds(inputResizeMinHeight);
        setManualInputHeight(Math.round(clampNumber(height, minHeight, maxHeight)));
    }, [inputResizeMinHeight]);

    const getCurrentInputHeight = useCallback(() => {
        const wrapper = inputWrapperRef.current;
        const fallbackHeight = manualInputHeight ?? inputResizeMinHeight;

        if (!wrapper) {
            return fallbackHeight;
        }

        return Math.ceil(wrapper.getBoundingClientRect().height || fallbackHeight);
    }, [inputResizeMinHeight, manualInputHeight]);

    const clearInputResizeRepeatHandleTimer = useCallback(() => {
        if (inputResizeRepeatHandleTimeoutRef.current !== null) {
            window.clearTimeout(inputResizeRepeatHandleTimeoutRef.current);
            inputResizeRepeatHandleTimeoutRef.current = null;
        }
    }, []);

    const clearInputResizeRepeatHandle = useCallback(() => {
        clearInputResizeRepeatHandleTimer();
        setInputResizeRepeatHandle(null);
    }, [clearInputResizeRepeatHandleTimer]);

    const showInputResizeRepeatHandle = useCallback((event: ReactMouseEvent<HTMLDivElement>) => {
        const wrapper = inputWrapperRef.current;

        if (!wrapper || !Number.isFinite(event.clientX) || !Number.isFinite(event.clientY)) {
            clearInputResizeRepeatHandle();
            return;
        }

        const rect = wrapper.getBoundingClientRect();
        const left = rect.left + 12;
        const width = Math.max(0, rect.width - 24);

        if (width <= 0) {
            clearInputResizeRepeatHandle();
            return;
        }

        clearInputResizeRepeatHandleTimer();
        setInputResizeRepeatHandle({
            top: event.clientY - INPUT_RESIZE_HANDLE_HEIGHT / 2,
            left,
            width,
        });
        inputResizeRepeatHandleTimeoutRef.current = window.setTimeout(
            clearInputResizeRepeatHandle,
            INPUT_RESIZE_REPEAT_HANDLE_TIMEOUT_MS
        );
    }, [clearInputResizeRepeatHandle, clearInputResizeRepeatHandleTimer]);

    const handleResizePointerDown = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        if (typeof event.button === 'number' && event.button !== 0) {
            return;
        }

        event.preventDefault();
        event.stopPropagation();

        if (event.detail > 1) {
            return;
        }

        const startHeight = getCurrentInputHeight();
        inputResizeStateRef.current = {
            pointerId: event.pointerId,
            startY: getPointerClientY(event),
            startHeight,
        };
        setIsResizingInput(true);
        resizeInputToHeight(startHeight);
        event.currentTarget.setPointerCapture?.(event.pointerId);
    }, [getCurrentInputHeight, resizeInputToHeight]);

    const updateInputResize = useCallback((pointerId: number, clientY: number) => {
        const resizeState = inputResizeStateRef.current;

        if (!resizeState || resizeState.pointerId !== pointerId) {
            return;
        }

        const nextHeight = resizeState.startHeight + resizeState.startY - clientY;
        inputResizeIsMaximizedRef.current = false;
        resizeInputToHeight(nextHeight);
    }, [resizeInputToHeight]);

    const stopInputResize = useCallback((pointerId?: number) => {
        const resizeState = inputResizeStateRef.current;

        if (resizeState && typeof pointerId === 'number' && resizeState.pointerId !== pointerId) {
            return;
        }

        inputResizeStateRef.current = null;
        setIsResizingInput(false);
    }, []);

    const handleResizePointerMove = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        event.preventDefault();
        updateInputResize(event.pointerId, getPointerClientY(event));
    }, [updateInputResize]);

    const finishInputResize = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        event.currentTarget.releasePointerCapture?.(event.pointerId);
        stopInputResize(event.pointerId);
    }, [stopInputResize]);

    const handleResizeDoubleClick = useCallback((event: ReactMouseEvent<HTMLDivElement>) => {
        event.preventDefault();
        event.stopPropagation();
        stopInputResize();
        showInputResizeRepeatHandle(event);

        const { minHeight, maxHeight } = getInputResizeBounds(inputResizeMinHeight);
        const currentHeight = Math.round(clampNumber(getCurrentInputHeight(), minHeight, maxHeight));
        const isMaximized = inputResizeIsMaximizedRef.current
            || Math.abs(currentHeight - maxHeight) <= INPUT_RESIZE_MAX_TOGGLE_TOLERANCE;

        if (isMaximized) {
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(minHeight);
            return;
        }

        inputResizeIsMaximizedRef.current = true;
        resizeInputToHeight(maxHeight);
    }, [getCurrentInputHeight, inputResizeMinHeight, resizeInputToHeight, showInputResizeRepeatHandle, stopInputResize]);

    useEffect(() => () => {
        clearInputResizeRepeatHandleTimer();
    }, [clearInputResizeRepeatHandleTimer]);

    useEffect(() => {
        if (!inputResizeRepeatHandle) {
            return undefined;
        }

        const handlePointerMove = (event: PointerEvent) => {
            const centerY = inputResizeRepeatHandle.top + INPUT_RESIZE_HANDLE_HEIGHT / 2;
            const isInsideX = event.clientX >= inputResizeRepeatHandle.left
                && event.clientX <= inputResizeRepeatHandle.left + inputResizeRepeatHandle.width;
            const isNearY = Math.abs(event.clientY - centerY) <= INPUT_RESIZE_REPEAT_HANDLE_POINTER_TOLERANCE;

            if (!isInsideX || !isNearY) {
                clearInputResizeRepeatHandle();
            }
        };

        window.addEventListener('pointermove', handlePointerMove, { passive: true });
        window.addEventListener('resize', clearInputResizeRepeatHandle);

        return () => {
            window.removeEventListener('pointermove', handlePointerMove);
            window.removeEventListener('resize', clearInputResizeRepeatHandle);
        };
    }, [clearInputResizeRepeatHandle, inputResizeRepeatHandle]);

    useEffect(() => {
        if (!isResizingInput) {
            return undefined;
        }

        const handleWindowPointerMove = (event: PointerEvent) => {
            const resizeState = inputResizeStateRef.current;

            if (!resizeState || resizeState.pointerId !== event.pointerId) {
                return;
            }

            event.preventDefault();
            updateInputResize(event.pointerId, Number.isFinite(event.clientY) ? event.clientY : resizeState.startY);
        };
        const handleWindowPointerEnd = (event: PointerEvent) => {
            stopInputResize(event.pointerId);
        };
        const handleWindowMouseMove = (event: MouseEvent) => {
            const resizeState = inputResizeStateRef.current;

            if (!resizeState) {
                return;
            }

            event.preventDefault();
            updateInputResize(resizeState.pointerId, Number.isFinite(event.clientY) ? event.clientY : resizeState.startY);
        };
        const handleWindowMouseEnd = () => {
            stopInputResize();
        };

        window.addEventListener('pointermove', handleWindowPointerMove);
        window.addEventListener('pointerup', handleWindowPointerEnd);
        window.addEventListener('pointercancel', handleWindowPointerEnd);
        window.addEventListener('mousemove', handleWindowMouseMove);
        window.addEventListener('mouseup', handleWindowMouseEnd);

        return () => {
            window.removeEventListener('pointermove', handleWindowPointerMove);
            window.removeEventListener('pointerup', handleWindowPointerEnd);
            window.removeEventListener('pointercancel', handleWindowPointerEnd);
            window.removeEventListener('mousemove', handleWindowMouseMove);
            window.removeEventListener('mouseup', handleWindowMouseEnd);
        };
    }, [isResizingInput, stopInputResize, updateInputResize]);

    const handleResizeKeyDown = useCallback((event: ReactKeyboardEvent<HTMLDivElement>) => {
        if (event.key === 'ArrowUp') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(getCurrentInputHeight() + INPUT_RESIZE_KEY_STEP);
        } else if (event.key === 'ArrowDown') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(getCurrentInputHeight() - INPUT_RESIZE_KEY_STEP);
        } else if (event.key === 'Home') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(inputResizeMinHeight);
        } else if (event.key === 'End') {
            event.preventDefault();
            const { maxHeight } = getInputResizeBounds(inputResizeMinHeight);
            inputResizeIsMaximizedRef.current = true;
            resizeInputToHeight(maxHeight);
        }
    }, [getCurrentInputHeight, inputResizeMinHeight, resizeInputToHeight]);

    const handlePrimaryActionClick = useCallback(() => {
        if (isStreaming) {
            onStopGenerating();
        } else {
            submitMessage();
        }
        syncResizableInputStateSoon();
    }, [isStreaming, onStopGenerating, submitMessage, syncResizableInputStateSoon]);

    return (
        <div className={styles.chatInputContainer}>
            <form className={`${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`} onSubmit={e => e.preventDefault()}>
                <div className={styles.inputRow}>
                    <div
                        ref={inputWrapperRef}
                        className={inputWrapperClassName}
                        style={inputWrapperStyle}
                        onClick={() => editorRef.current?.focus()}
                    >
                        <div
                            className={styles.inputResizeHandle}
                            role="separator"
                            aria-label={INPUT_RESIZE_HANDLE_LABEL}
                            aria-orientation="horizontal"
                            tabIndex={0}
                            onClick={(event) => event.stopPropagation()}
                            onPointerDown={handleResizePointerDown}
                            onPointerMove={handleResizePointerMove}
                            onPointerUp={finishInputResize}
                            onPointerCancel={finishInputResize}
                            onDoubleClick={handleResizeDoubleClick}
                            onKeyDown={handleResizeKeyDown}
                        />
                        {inputResizeRepeatHandle && (
                            <div
                                className={styles.inputResizeRepeatHandle}
                                style={inputResizeRepeatHandleStyle}
                                onClick={(event) => event.stopPropagation()}
                                onPointerDown={handleResizePointerDown}
                                onPointerMove={handleResizePointerMove}
                                onPointerUp={finishInputResize}
                                onPointerCancel={finishInputResize}
                                onDoubleClick={handleResizeDoubleClick}
                            />
                        )}
                        <div className={styles.mainInputRow}>
                            <ScrollOverlay
                                ref={editableScrollAreaRef}
                                className={editableScrollAreaClassName}
                                hideHorizontalScrollbar
                                hideScrollbarsWhenIdle
                                verticalOverlayScope="self"
                            >
                                <div
                                    ref={editorRef}
                                    className={editableAreaClassName}
                                    contentEditable={true}
                                    onInput={handleEditorInput}
                                    onPaste={handleEditorPaste}
                                    onKeyDown={handleEditorKeyDown}
                                    data-placeholder={CHAT_INPUT_PLACEHOLDER}
                                    role="textbox"
                                    aria-label={CHAT_INPUT_PLACEHOLDER}
                                    aria-multiline={true}
                                />
                            </ScrollOverlay>
                        </div>
                        <div className={styles.toolbarRow}>
                            <Tooltip
                                content={interactionMode === 'CHAT' ? 'Режим чата' : 'Агентский режим'}
                                position="top"
                            >
                                <button
                                    type="button"
                                    className={`${styles.modeToggleButton} ${interactionMode === 'AGENT' ? styles.modeToggleButtonActive : ''}`}
                                    onClick={toggleInteractionMode}
                                    disabled={isLoading}
                                    aria-label={`Переключить режим: сейчас ${interactionMode === 'CHAT' ? 'чат' : 'агент'}`}
                                    aria-pressed={interactionMode === 'AGENT'}
                                    title={interactionMode === 'CHAT' ? 'Режим чата' : 'Агентский режим'}
                                >
                                    {interactionMode === 'CHAT' ? <MessageCircle size={18} /> : <Bot size={18} />}
                                    <span>{interactionMode === 'CHAT' ? 'Чат' : 'Агент'}</span>
                                </button>
                            </Tooltip>
                            <Tooltip content="Вызвать агента" position="top">
                                <button
                                    type="button"
                                    className={`${styles.toolbarButton} ${mentionState.isOpen ? styles.toolbarButtonActive : ''}`}
                                    aria-label="Вызвать агента"
                                    title="Вызвать агента"
                                    aria-haspopup="menu"
                                    aria-expanded={mentionState.isOpen}
                                    onClick={openAgentMenu}
                                    disabled={isLoading}
                                >
                                    <Bot size={18} />
                                </button>
                            </Tooltip>
                            <Tooltip content="Упомянуть источник знаний" position="top">
                                <button
                                    type="button"
                                    className={`${styles.toolbarButton} ${knowledgeState.isOpen ? styles.toolbarButtonActive : ''}`}
                                    aria-label="Упомянуть источник знаний"
                                    title="Упомянуть источник знаний"
                                    aria-haspopup="menu"
                                    aria-expanded={knowledgeState.isOpen}
                                    onClick={openKnowledgeMenu}
                                    disabled={isLoading}
                                >
                                    <AtSign size={18} />
                                </button>
                            </Tooltip>
                            <Tooltip content="Вставить промпт" position="top">
                                <button
                                    type="button"
                                    className={styles.toolbarButton}
                                    onClick={openPromptMenu}
                                    disabled={isLoading}
                                    aria-label="Вставить промпт"
                                    title="Вставить промпт"
                                >
                                    <Library size={18} />
                                </button>
                            </Tooltip>
                            <Tooltip content="Прикрепить файл" position="top">
                                <button
                                    type="button"
                                    className={styles.toolbarButton}
                                    onClick={handleAttachClick}
                                    disabled={isLoading || isUploading}
                                    aria-label="Прикрепить файл"
                                    title="Прикрепить файл"
                                >
                                    {isUploading ? <Loader2 size={18} className="animate-spin" /> : <Plus size={18} />}
                                </button>
                            </Tooltip>
                            {hasContextPills && (
                                <div className={styles.contextPillsContainer} aria-label="Контекст запроса">
                                    {attachedFiles.map(file => (
                                        <div key={file.id} className={styles.filePill}>
                                            <FileText size={14} />
                                            <span className={styles.attachmentName}>{file.fileName}</span>
                                            <button type="button" className={styles.removeAttachmentButton} onClick={() => onClearSelection()}>
                                                <X size={14}/>
                                            </button>
                                        </div>
                                    ))}
                                    {agentMentionCount > 0 && (
                                        <span className={styles.contextPill}>
                                            <Bot size={13} />
                                            {countLabel(agentMentionCount, 'агент', 'агента', 'агентов')}
                                        </span>
                                    )}
                                    {knowledgeMentionCount > 0 && (
                                        <span className={styles.contextPill}>
                                            <Book size={13} />
                                            {countLabel(knowledgeMentionCount, 'источник', 'источника', 'источников')}
                                        </span>
                                    )}
                                    {promptUsageCount > 0 && (
                                        <span className={styles.contextPill}>
                                            <Library size={13} />
                                            {countLabel(promptUsageCount, 'промпт', 'промпта', 'промптов')}
                                        </span>
                                    )}
                                </div>
                            )}
                            <div className={styles.toolbarSpacer} />
                            {composerStatus && (
                                <span
                                    className={`${styles.composerStatus} ${sendDisabledReason === 'overLimit' ? styles.composerStatusError : ''}`}
                                    aria-live="polite"
                                >
                                    {sendDisabledReason === 'uploading' && <Loader2 size={13} className="animate-spin" />}
                                    {composerStatus}
                                </span>
                            )}
                            {showCharacterCount && (
                                <span
                                    className={`${styles.characterCounter} ${isOverLimit ? styles.characterCounterError : ''}`}
                                    aria-live="polite"
                                >
                                    {inputLength}/{queryLimit}
                                </span>
                            )}
                            <div
                                ref={modelSelectorRef}
                                className={styles.modelSelector}
                                onClick={(event) => event.stopPropagation()}
                            >
                                <Tooltip content={`Модель: ${selectedModel.label}`} position="top">
                                    <button
                                        type="button"
                                        className={`${styles.modelButton} ${isModelMenuOpen ? styles.modelButtonActive : ''}`}
                                        onClick={() => setIsModelMenuOpen((open) => !open)}
                                        onKeyDown={(event) => {
                                            if (event.key === 'Escape') {
                                                setIsModelMenuOpen(false);
                                            }
                                        }}
                                        disabled={isLoading}
                                        aria-haspopup="menu"
                                        aria-expanded={isModelMenuOpen}
                                        aria-label={`Выбрать модель: ${selectedModel.label}`}
                                        title={`Модель: ${selectedModel.label}`}
                                    >
                                        <span className={styles.modelButtonText}>{selectedModel.label}</span>
                                    </button>
                                </Tooltip>
                                {isModelMenuOpen && (
                                    <SelectionPopover align="end" size="md" role="menu" aria-label="Выбор модели">
                                        <div className={selectionPopoverStyles.list}>
                                            {modelOptions.map((option) => {
                                                const isSelected = option.value === selectedModel.value;
                                                return (
                                                    <button
                                                        key={option.value || 'auto'}
                                                        type="button"
                                                        className={`${selectionPopoverStyles.item} ${isSelected ? selectionPopoverStyles.itemActive : ''}`}
                                                        onClick={() => selectModel(option.value)}
                                                        role="menuitemradio"
                                                        aria-checked={isSelected}
                                                    >
                                                        <span className={selectionPopoverStyles.itemContent}>
                                                            <span className={selectionPopoverStyles.itemTitle}>{option.label}</span>
                                                            <span className={selectionPopoverStyles.itemDescription}>{option.description}</span>
                                                        </span>
                                                        {isSelected && <Check size={16} className={selectionPopoverStyles.itemCheck} />}
                                                    </button>
                                                );
                                            })}
                                            {isModelsLoading && (
                                                <div className={selectionPopoverStyles.status}>
                                                    <Loader2 size={14} className="animate-spin" />
                                                    <span>Загрузка моделей</span>
                                                </div>
                                            )}
                                            {!isModelsLoading && chatModels.length === 0 && (
                                                <div className={selectionPopoverStyles.status}>Нет доступных чат-моделей</div>
                                            )}
                                        </div>
                                    </SelectionPopover>
                                )}
                            </div>
                            <div className={styles.submitButtonSlot}>
                                <Tooltip
                                    content={submitTooltipContent}
                                    position="top"
                                >
                                    <button
                                        type="button"
                                        onClick={handlePrimaryActionClick}
                                        disabled={!isStreaming && isSendDisabled}
                                        className={styles.submitButton}
                                        aria-label={isStreaming ? "Остановить генерацию" : "Отправить запрос"}
                                        title={typeof submitTooltipContent === 'string' ? submitTooltipContent : 'Отправить запрос'}
                                    >
                                        {isStreaming ? (
                                            <>
                                                <Square size={16} fill="currentColor" />
                                                <span className={styles.submitButtonLabel}>Стоп</span>
                                            </>
                                        ) : (
                                            <>
                                                <span className={styles.submitButtonLabel}>Отправить</span>
                                                <CornerDownLeft size={16} aria-hidden="true" />
                                            </>
                                        )}
                                    </button>
                                </Tooltip>
                            </div>
                        </div>
                    </div>
                </div>

                {mentionState.isOpen && (
                    <div className={styles.mentionMenu} role="menu">
                        {mentionState.filteredAgents.map((agent, idx) => (
                            <div
                                key={agent.name}
                                className={`${styles.mentionItem} ${idx === mentionState.activeIndex ? styles.active : ''}`}
                                onMouseDown={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
                                    if (e.button === 0) {
                                        mentionState.selectAgent(agent);
                                    }
                                }}
                            >
                                <Bot className={styles.mentionItemIcon} />
                                <strong>{agent.name}</strong>
                            </div>
                        ))}
                    </div>
                )}
                {knowledgeState.isOpen && (
                    <div className={styles.mentionMenu} role="menu">
                        {knowledgeState.filteredPages.map((page, idx) => (
                            <div
                                key={page.id}
                                className={`${styles.mentionItem} ${idx === knowledgeState.activeIndex ? styles.active : ''}`}
                                onMouseDown={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
                                    if (e.button === 0) {
                                        knowledgeState.selectPage(page);
                                    }
                                }}
                                onContextMenu={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
                                }}
                            >
                                <Book className={styles.mentionItemIcon} />
                                <strong>{page.title}</strong>
                            </div>
                        ))}
                    </div>
                )}
                {promptState.isOpen && (
                    <PromptPickerMenu
                        isOpen={promptState.isOpen}
                        prompts={promptState.filteredPrompts}
                        searchTerm={promptState.searchTerm}
                        onClose={promptState.closePicker}
                        onSearchTermChange={promptState.setSearchTerm}
                        onSelectPrompt={promptState.selectPrompt}
                        autoFocusSearch={promptState.autoFocusSearch}
                    />
                )}
            </form>

            <PromptVariableDialog
                prompt={promptDialog.prompt}
                variables={promptDialog.variables}
                applyLabel={promptDialogApplyLabel}
                onClose={closePromptDialog}
                onApply={renderPendingPrompt}
            />

            <input type="file" ref={fileInputRef} onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) onUpload(file);
                e.target.value = '';
            }} style={{ display: 'none' }} />
        </div>
    );
};
