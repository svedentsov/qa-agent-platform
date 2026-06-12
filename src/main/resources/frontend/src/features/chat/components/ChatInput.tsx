import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ArrowUp, Square, Plus, Loader2, Bot, Book, X, FileText, AtSign, Library, Check, MessageCircle } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import { useClickOutside } from '@/hooks/useClickOutside';
import { ChatInteractionMode, FileDto, OllamaModel, PromptUsage } from '@/types';
import { PromptVariableDialog } from './PromptVariableDialog';
import { PromptPickerMenu } from './PromptPickerMenu';
import styles from './ChatInput.module.css';

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode?: ChatInteractionMode) => void;
    onStopGenerating: () => void;
    onUpload: (file: File) => void;
    isLoading: boolean;
    isUploading: boolean;
    showScrollButton: boolean;
    onScrollToBottom: () => void;
    selectedFileIds: Set<string>;
    onClearSelection: () => void;
    layoutMode: 'full' | 'centered';
}

const MODEL_SELECTION_STORAGE_KEY = 'chat.selectedModelName';
const CHAT_INPUT_PLACEHOLDER = 'Спросите что угодно или введите @, чтобы добавить контекст';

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

export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        showScrollButton, onScrollToBottom, selectedFileIds,
        onClearSelection, layoutMode
    } = props;

    const queryClient = useQueryClient();
    const modelSelectorRef = useRef<HTMLDivElement>(null);
    const [selectedModelName, setSelectedModelName] = useState(readStoredModelName);
    const [isModelMenuOpen, setIsModelMenuOpen] = useState(false);
    const { data: models = [], isLoading: isModelsLoading, isError: isModelsError } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
        staleTime: 30_000,
    });
    const filesData = queryClient.getQueryData<{content: FileDto[]}>(['files', 0, 20, {id:'createdAt', desc:true}, '']);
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
    const {
        editorRef, fileInputRef, inputLength, agentMentionCount, knowledgeMentionCount, promptUsageCount,
        queryLimit, isOverLimit, isSendDisabled, sendDisabledReason, isStreaming,
        interactionMode, toggleInteractionMode,
        handleAttachClick, handleInput, handlePaste, handleKeyDown, submitMessage,
        mentionState, knowledgeState, promptState, toggleKnowledgeMenu,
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
                : null;
    const submitTooltipContent = isStreaming
        ? 'Остановить генерацию'
        : sendDisabledReason === 'uploading'
            ? 'Дождитесь окончания загрузки файла'
            : sendDisabledReason === 'overLimit'
                ? `Запрос длиннее ${queryLimit} символов`
                : (
                    <div className={styles.submitTooltip}>
                        <span>Отправить запрос (Enter)</span>
                        <span>Новая строка (Shift + Enter)</span>
                    </div>
                );

    useClickOutside(modelSelectorRef, () => setIsModelMenuOpen(false));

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

    return (
        <div className={styles.chatInputContainer}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form className={`${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`} onSubmit={e => e.preventDefault()}>
                <div className={styles.inputRow}>
                    <div className={styles.inputWrapper} onClick={() => editorRef.current?.focus()}>
                        <div className={styles.mainInputRow}>
                            <div
                                ref={editorRef}
                                className={styles.editableArea}
                                contentEditable={true}
                                onInput={handleInput}
                                onPaste={handlePaste}
                                onKeyDown={handleKeyDown}
                                data-placeholder={CHAT_INPUT_PLACEHOLDER}
                                role="textbox"
                                aria-label={CHAT_INPUT_PLACEHOLDER}
                                aria-multiline={true}
                            />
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
                            <Tooltip content="Упомянуть источник знаний" position="top">
                                <button
                                    type="button"
                                    className={styles.toolbarButton}
                                    aria-label="Упомянуть источник знаний"
                                    title="Упомянуть источник знаний"
                                    onClick={() => {
                                        const editor = editorRef.current;
                                        if (!editor) return;

                                        if (knowledgeState.isOpen) {
                                            const text = editor.innerText;
                                            const lastAtIndex = text.lastIndexOf('@');
                                            if (lastAtIndex !== -1) {
                                                editor.innerText = text.slice(0, lastAtIndex) + text.slice(lastAtIndex + 1);
                                                editor.focus();
                                                const selection = window.getSelection();
                                                if (selection) {
                                                    const range = document.createRange();
                                                    range.setStart(editor.firstChild || editor, lastAtIndex);
                                                    range.collapse(true);
                                                    selection.removeAllRanges();
                                                    selection.addRange(range);
                                                }
                                            }
                                            toggleKnowledgeMenu();
                                            return;
                                        }

                                        editor.focus();
                                        const selection = window.getSelection();
                                        if (selection) {
                                            const range = document.createRange();
                                            range.selectNodeContents(editor);
                                            range.collapse(false);
                                            selection.removeAllRanges();
                                            selection.addRange(range);
                                            const textNode = document.createTextNode('@');
                                            range.insertNode(textNode);
                                            range.setStartAfter(textNode);
                                            range.collapse(true);
                                            selection.removeAllRanges();
                                            selection.addRange(range);
                                            editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
                                        }
                                    }}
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
                                <div className={styles.contextPillsContainer} aria-label="Active request context">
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
                                            {agentMentionCount} agent
                                        </span>
                                    )}
                                    {knowledgeMentionCount > 0 && (
                                        <span className={styles.contextPill}>
                                            <Book size={13} />
                                            {knowledgeMentionCount} knowledge
                                        </span>
                                    )}
                                    {promptUsageCount > 0 && (
                                        <span className={styles.contextPill}>
                                            <Library size={13} />
                                            {promptUsageCount} prompt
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
                                        onClick={isStreaming ? onStopGenerating : submitMessage}
                                        disabled={!isStreaming && isSendDisabled}
                                        className={styles.submitButton}
                                        aria-label={isStreaming ? "Остановить генерацию" : "Отправить запрос"}
                                        title={typeof submitTooltipContent === 'string' ? submitTooltipContent : 'Отправить запрос'}
                                    >
                                        {isStreaming ? <Square size={18} fill="currentColor" /> : <ArrowUp size={18} />}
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
