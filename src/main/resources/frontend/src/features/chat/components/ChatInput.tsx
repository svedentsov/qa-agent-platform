import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { KeyboardEvent as ReactKeyboardEvent } from 'react';
import { Loader2, Bot, Book } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { ScrollOverlay } from '@/components/scroll';
import { useClickOutside } from '@/hooks/useClickOutside';
import { ChatAgentMention, ChatInteractionMode, PromptUsage } from '@/types';
import type { FileDto } from '@/features/knowledge/types/fileApiTypes';
import { PromptVariableDialog } from './PromptVariableDialog';
import { PromptPickerMenu } from './PromptPickerMenu';
import { ChatInputContextPills } from './ChatInputContextPills';
import { ChatInputFileSelector } from './ChatInputFileSelector';
import { ChatInputModelSelector } from './ChatInputModelSelector';
import { ChatInputPrimaryToolbar } from './ChatInputPrimaryToolbar';
import { ChatInputRuntimeControls } from './ChatInputRuntimeControls';
import { ChatInputSubmitButton } from './ChatInputSubmitButton';
import {
    AUTO_MODEL_OPTION,
    MODEL_SELECTION_STORAGE_KEY,
    ModelOption,
    formatModelDescription,
    isChatCapableModel,
    readStoredModelName
} from './chatInputModels';
import { INPUT_RESIZE_HANDLE_LABEL } from './chatInputResize';
import { useChatInputResize } from './useChatInputResize';
import styles from './ChatInput.module.css';

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode?: ChatInteractionMode, agentMentions?: ChatAgentMention[]) => void;
    onStopGenerating: () => void;
    onRequestRuntimeStatus: () => void;
    onSteerRuntime: (message: string) => boolean | Promise<boolean>;
    onApproveRuntime: () => boolean | Promise<boolean>;
    onRejectRuntime: () => boolean | Promise<boolean>;
    onCancelRuntime: () => boolean | Promise<boolean>;
    onResumeRuntime: () => boolean | Promise<boolean>;
    onUpload: (file: File) => void;
    uploadFailures: Array<{ id: string; fileName: string; error: string }>;
    onRetryUpload: (uploadId: string) => void;
    onDismissUpload: (uploadId: string) => void;
    onToggleFileSelection: (fileId: string) => void;
    isLoading: boolean;
    isUploading: boolean;
    selectedFileIds: Set<string>;
    onClearSelection: () => void;
    layoutMode: 'full' | 'centered';
}

const CHAT_INPUT_PLACEHOLDER = 'Спросите что угодно или введите @, чтобы добавить контекст';
const FILE_PICKER_PAGE_SIZE = 20;

export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onRequestRuntimeStatus, onSteerRuntime, onApproveRuntime, onRejectRuntime,
        onCancelRuntime, onResumeRuntime, onUpload, onToggleFileSelection, isLoading, isUploading,
        uploadFailures, onRetryUpload, onDismissUpload, selectedFileIds, onClearSelection, layoutMode
    } = props;

    const modelSelectorRef = useRef<HTMLDivElement>(null);
    const fileSelectorRef = useRef<HTMLDivElement>(null);
    const toolbarRowRef = useRef<HTMLDivElement>(null);
    const runtimeControlMenuRef = useRef<HTMLDivElement>(null);
    const [selectedModelName, setSelectedModelName] = useState(readStoredModelName);
    const [isModelMenuOpen, setIsModelMenuOpen] = useState(false);
    const [isFileMenuOpen, setIsFileMenuOpen] = useState(false);
    const [isRuntimeControlMenuOpen, setIsRuntimeControlMenuOpen] = useState(false);
    const [fileSearchQuery, setFileSearchQuery] = useState('');
    const [filePage, setFilePage] = useState(0);
    const [knownFiles, setKnownFiles] = useState<FileDto[]>([]);
    const { data: models = [], isLoading: isModelsLoading, isError: isModelsError } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
        staleTime: 30_000,
    });
    const filesQueryKey = useMemo(
        () => ['files', filePage, FILE_PICKER_PAGE_SIZE, { id: 'createdAt', desc: true }, fileSearchQuery] as const,
        [filePage, fileSearchQuery],
    );
    const { data: filesData } = useQuery({
        queryKey: filesQueryKey,
        queryFn: () => api.getFiles({
            page: filePage,
            size: FILE_PICKER_PAGE_SIZE,
            sort: 'createdAt',
            direction: 'DESC',
            query: fileSearchQuery,
        }),
        staleTime: 30_000,
        refetchInterval: (query) => query.state.data?.content.some(file =>
            file.source && !['READY', 'FAILED', 'QUARANTINED', 'DELETED'].includes(file.source.status)
        ) ? 1_000 : false,
    });
    const recentFiles = filesData?.content || [];
    useEffect(() => {
        if (recentFiles.length === 0) return;
        setKnownFiles(current => {
            const merged = new Map(current.map(file => [file.id, file]));
            recentFiles.forEach(file => merged.set(file.id, file));
            return [...merged.values()];
        });
    }, [filesData]);
    const attachedFiles = useMemo(() => {
        const merged = new Map(knownFiles.map(file => [file.id, file]));
        recentFiles.forEach(file => merged.set(file.id, file));
        return [...merged.values()].filter(file => selectedFileIds.has(file.id));
    }, [knownFiles, recentFiles, selectedFileIds]);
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
    const {
        editorRef, fileInputRef, inputLength, agentMentionCount, knowledgeMentionCount, promptUsageCount,
        queryLimit, isOverLimit, isSendDisabled, sendDisabledReason, isStreaming,
        interactionMode, toggleInteractionMode,
        handleAttachClick, handleInput, handlePaste, handleKeyDown, submitMessage,
        mentionState, knowledgeState, promptState, openAgentMenu,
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
    const {
        inputWrapperRef,
        editableScrollAreaRef,
        inputResizeRepeatHandle,
        inputWrapperClassName,
        editableScrollAreaClassName,
        editableAreaClassName,
        inputWrapperStyle,
        inputResizeRepeatHandleStyle,
        handleEditorInput,
        handleEditorPaste,
        handleEditorKeyDown,
        syncResizableInputStateSoon,
        handleResizePointerDown,
        handleResizePointerMove,
        finishInputResize,
        handleResizeDoubleClick,
        handleResizeKeyDown,
    } = useChatInputResize({
        editorRef,
        agentMentionCount,
        inputLength,
        knowledgeMentionCount,
        promptUsageCount,
        selectedFileCount: selectedFileIds.size,
        handleInput,
        handlePaste,
        handleKeyDown,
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
            ? 'Сессия занята: сообщение можно отправить после завершения. Команды управления доступны.'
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
    useClickOutside(modelSelectorRef, () => setIsModelMenuOpen(false));
    useClickOutside(fileSelectorRef, () => setIsFileMenuOpen(false));
    useClickOutside(runtimeControlMenuRef, () => setIsRuntimeControlMenuOpen(false));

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

    const handlePrimaryActionClick = useCallback(() => {
        if (isStreaming) {
            onStopGenerating();
        } else {
            submitMessage();
        }
        syncResizableInputStateSoon();
    }, [isStreaming, onStopGenerating, submitMessage, syncResizableInputStateSoon]);

    const getToolbarFocusableControls = useCallback(() => {
        const toolbar = toolbarRowRef.current;
        if (!toolbar) {
            return [];
        }

        return Array.from(toolbar.querySelectorAll<HTMLElement>(
            'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
        )).filter((element) => (
            element.tabIndex >= 0
            && element.getAttribute('aria-hidden') !== 'true'
        ));
    }, []);

    const focusFirstToolbarControl = useCallback(() => {
        const focusableControls = getToolbarFocusableControls();
        const firstControl = focusableControls[0];

        if (!firstControl) {
            return false;
        }

        firstControl.focus();
        return document.activeElement === firstControl;
    }, [getToolbarFocusableControls]);

    const handleToolbarKeyDown = useCallback((event: ReactKeyboardEvent<HTMLDivElement>) => {
        if (event.key !== 'Tab' || event.altKey || event.ctrlKey || event.metaKey) {
            return;
        }

        const controls = getToolbarFocusableControls();
        const currentControl = (event.target as HTMLElement).closest<HTMLElement>(
            'button, [href], input, select, textarea, [tabindex]'
        );
        const currentIndex = currentControl ? controls.indexOf(currentControl) : -1;

        if (currentIndex < 0) {
            return;
        }

        if (event.shiftKey && currentIndex === 0) {
            event.preventDefault();
            editorRef.current?.focus();
            return;
        }

        const nextIndex = currentIndex + (event.shiftKey ? -1 : 1);
        const nextControl = controls[nextIndex];

        if (!nextControl) {
            return;
        }

        event.preventDefault();
        nextControl.focus();
    }, [editorRef, getToolbarFocusableControls]);

    const handleEditorKeyDownWithToolbarNavigation = useCallback((event: ReactKeyboardEvent<HTMLDivElement>) => {
        if (
            event.key === 'Tab'
            && !event.shiftKey
            && !event.altKey
            && !event.ctrlKey
            && !event.metaKey
            && !mentionState.isOpen
            && !knowledgeState.isOpen
            && !promptState.isOpen
            && focusFirstToolbarControl()
        ) {
            event.preventDefault();
            return;
        }

        handleEditorKeyDown(event);
    }, [
        focusFirstToolbarControl,
        handleEditorKeyDown,
        knowledgeState.isOpen,
        mentionState.isOpen,
        promptState.isOpen,
    ]);

    const canSteerRuntime = isStreaming && !isOverLimit;

    const handleSteerRuntimeClick = useCallback(async () => {
        if (!canSteerRuntime) {
            return;
        }

        const editor = editorRef.current;
        const message = (editor?.innerText ?? editor?.textContent ?? '').trim();
        if (!editor) {
            return;
        }

        const accepted = await onSteerRuntime(message);
        if (accepted === false) {
            return;
        }

        editor.innerHTML = '';
        handleInput();
        syncResizableInputStateSoon();
    }, [canSteerRuntime, handleInput, onSteerRuntime, syncResizableInputStateSoon]);

    const handleRuntimeControlMenuAction = useCallback((action: () => boolean | Promise<boolean>) => {
        setIsRuntimeControlMenuOpen(false);
        void action();
    }, []);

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
                                    data-testid="chat-composer"
                                    contentEditable={true}
                                    onInput={handleEditorInput}
                                    onPaste={handleEditorPaste}
                                    onKeyDown={handleEditorKeyDownWithToolbarNavigation}
                                    data-placeholder={CHAT_INPUT_PLACEHOLDER}
                                    role="textbox"
                                    aria-label={CHAT_INPUT_PLACEHOLDER}
                                    aria-multiline={true}
                                />
                            </ScrollOverlay>
                        </div>
                        <div ref={toolbarRowRef} className={styles.toolbarRow} onKeyDown={handleToolbarKeyDown}>
                            <ChatInputPrimaryToolbar
                                interactionMode={interactionMode}
                                toggleInteractionMode={toggleInteractionMode}
                                isLoading={isLoading}
                                isUploading={isUploading}
                                isAgentMenuOpen={mentionState.isOpen}
                                openAgentMenu={openAgentMenu}
                                openPromptMenu={openPromptMenu}
                                handleAttachClick={handleAttachClick}
                            />
                            <ChatInputFileSelector
                                fileSelectorRef={fileSelectorRef}
                                isFileMenuOpen={isFileMenuOpen}
                                setIsFileMenuOpen={setIsFileMenuOpen}
                                isLoading={isLoading}
                                recentFiles={recentFiles}
                                searchQuery={fileSearchQuery}
                                onSearchQueryChange={(query) => {
                                    setFileSearchQuery(query);
                                    setFilePage(0);
                                }}
                                page={filesData?.number ?? filePage}
                                totalPages={filesData?.totalPages ?? 1}
                                onPageChange={setFilePage}
                                selectedFileIds={selectedFileIds}
                                onToggleFileSelection={onToggleFileSelection}
                            />
                            {hasContextPills && (
                                <ChatInputContextPills
                                    attachedFiles={attachedFiles}
                                    agentMentionCount={agentMentionCount}
                                    knowledgeMentionCount={knowledgeMentionCount}
                                    promptUsageCount={promptUsageCount}
                                    onRemoveFile={onToggleFileSelection}
                                />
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
                            <ChatInputModelSelector
                                modelSelectorRef={modelSelectorRef}
                                isModelMenuOpen={isModelMenuOpen}
                                setIsModelMenuOpen={setIsModelMenuOpen}
                                isLoading={isLoading}
                                isModelsLoading={isModelsLoading}
                                chatModelCount={chatModels.length}
                                selectedModel={selectedModel}
                                modelOptions={modelOptions}
                                selectModel={selectModel}
                            />
                            <ChatInputRuntimeControls
                                isStreaming={isStreaming}
                                canSteerRuntime={canSteerRuntime}
                                runtimeControlMenuRef={runtimeControlMenuRef}
                                isRuntimeControlMenuOpen={isRuntimeControlMenuOpen}
                                setIsRuntimeControlMenuOpen={setIsRuntimeControlMenuOpen}
                                handleSteerRuntimeClick={handleSteerRuntimeClick}
                                onRequestRuntimeStatus={onRequestRuntimeStatus}
                                onApproveRuntime={onApproveRuntime}
                                onRejectRuntime={onRejectRuntime}
                                onCancelRuntime={onCancelRuntime}
                                onResumeRuntime={onResumeRuntime}
                                handleRuntimeControlMenuAction={handleRuntimeControlMenuAction}
                            />
                            <ChatInputSubmitButton
                                isStreaming={isStreaming}
                                isSendDisabled={isSendDisabled}
                                submitTooltipContent={submitTooltipContent}
                                handlePrimaryActionClick={handlePrimaryActionClick}
                            />
                        </div>
                    </div>
                </div>

                {uploadFailures.length > 0 && (
                    <div className={styles.uploadFailureList} aria-label="Ошибки загрузки файлов">
                        {uploadFailures.map(failure => (
                            <div key={failure.id} className={styles.uploadFailureItem} role="alert">
                                <div className={styles.uploadFailureText}>
                                    <strong>{failure.fileName}</strong>
                                    <span>{failure.error}</span>
                                </div>
                                <div className={styles.uploadFailureActions}>
                                    <button
                                        type="button"
                                        onClick={() => onRetryUpload(failure.id)}
                                        aria-label={`Повторить загрузку файла ${failure.fileName}`}
                                    >
                                        Повторить
                                    </button>
                                    <button
                                        type="button"
                                        onClick={() => onDismissUpload(failure.id)}
                                        aria-label={`Убрать ошибку загрузки файла ${failure.fileName}`}
                                    >
                                        Убрать
                                    </button>
                                </div>
                            </div>
                        ))}
                    </div>
                )}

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
                        {mentionState.filteredAgents.length === 0 && (
                            <div className={styles.mentionEmpty}>Агенты не найдены</div>
                        )}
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
                        insertMode={promptState.insertMode}
                        onInsertModeChange={promptState.setInsertMode}
                        quickFilter={promptState.quickFilter}
                        onQuickFilterChange={promptState.setQuickFilter}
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

            <input type="file" ref={fileInputRef} data-testid="chat-upload-input" aria-label="Выбрать файл для загрузки" onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) onUpload(file);
                e.target.value = '';
            }} style={{ display: 'none' }} />
        </div>
    );
};
