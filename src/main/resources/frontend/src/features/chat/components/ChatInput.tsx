import React, { FC, useEffect } from 'react';
import { Send, Square, Paperclip, Loader2, Bot, Book, X, FileText, AtSign, Library } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { FileDto, PromptUsage } from '@/types';
import { PromptVariableDialog } from './PromptVariableDialog';
import { PromptPickerMenu } from './PromptPickerMenu';
import styles from './ChatInput.module.css';

const APPROX_CHARS_PER_TOKEN = 4;
const FALLBACK_CONTEXT_WINDOW_TOKENS = 4096;

const parsePositiveIntegerSetting = (value: unknown): number | null => {
    const parsed = Number(value);
    return Number.isFinite(parsed) && parsed > 0 ? Math.floor(parsed) : null;
};

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[]) => void;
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

export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        showScrollButton, onScrollToBottom, selectedFileIds,
        onClearSelection, layoutMode
    } = props;

    const {
        editorRef, fileInputRef, inputLength, agentMentionCount, knowledgeMentionCount, promptUsageCount,
        queryLimit, isOverLimit, isSendDisabled, sendDisabledReason, isStreaming,
        handleAttachClick, handleInput, handlePaste, handleKeyDown, submitMessage,
        mentionState, knowledgeState, promptState, toggleKnowledgeMenu,
        openPromptMenu, promptDialog, closePromptDialog, renderPendingPrompt
    } = useChatInput({ onSendMessage, onUpload, onClearSelection, selectedFileIds, isLoading, isUploading });

    const queryClient = useQueryClient();
    const { data: systemSettings = {} } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
        staleTime: 1000 * 60,
    });
    const filesData = queryClient.getQueryData<{content: FileDto[]}>(['files', 0, 20, {id:'createdAt', desc:true}, '']);
    const attachedFiles = (filesData?.content || []).filter(f => selectedFileIds.has(f.id));
    const showCharacterCount = inputLength > queryLimit * 0.8 || isOverLimit;
    const hasContextPills = attachedFiles.length > 0 || agentMentionCount > 0 || knowledgeMentionCount > 0 || promptUsageCount > 0;
    const ollamaContextWindow = parsePositiveIntegerSetting(systemSettings['spring.ai.ollama.chat.options.num-ctx']);
    const ragContextWindow = parsePositiveIntegerSetting(systemSettings['app.context.max-tokens']);
    const contextWindowLimit = ollamaContextWindow ?? ragContextWindow ?? FALLBACK_CONTEXT_WINDOW_TOKENS;
    const contextWindowSource = ollamaContextWindow
        ? 'spring.ai.ollama.chat.options.num-ctx'
        : ragContextWindow
            ? 'app.context.max-tokens'
            : 'значение по умолчанию';
    const estimatedContextTokens = Math.ceil(inputLength / APPROX_CHARS_PER_TOKEN);
    const contextUsagePercent = contextWindowLimit > 0
        ? Math.min(100, Math.round((estimatedContextTokens / contextWindowLimit) * 100))
        : 0;
    const isContextWindowExceeded = estimatedContextTokens > contextWindowLimit;
    const contextWindowColor = isOverLimit || isContextWindowExceeded
        ? 'hsl(var(--destructive))'
        : contextUsagePercent >= 85
            ? 'hsl(35 92% 50%)'
            : contextUsagePercent >= 65
                ? 'hsl(199 89% 48%)'
                : 'hsl(160 84% 39%)';
    const contextWindowStyle = {
        '--context-window-progress': `${contextUsagePercent}%`,
        '--context-window-color': contextWindowColor,
    } as React.CSSProperties;
    const contextWindowTooltip = (
        <div className={styles.contextWindowTooltip}>
            <strong>Контекстное окно</strong>
            <span>Заполнено примерно на {contextUsagePercent}%</span>
            <span>~{estimatedContextTokens}/{contextWindowLimit} токенов ввода</span>
            <span>Источник: {contextWindowSource}</span>
            <span>Лимит поля: {inputLength}/{queryLimit} символов</span>
        </div>
    );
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

    useEffect(() => {
        editorRef.current?.focus();
    }, [editorRef]);

    return (
        <div className={styles.chatInputContainer}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form className={`${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`} onSubmit={e => e.preventDefault()}>
                <div className={styles.inputRow}>
                    <div className={styles.inputWrapper} onClick={() => editorRef.current?.focus()}>
                        {hasContextPills && (
                            <div className={styles.contextPillsContainer} aria-label="Активный контекст запроса">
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

                        <div className={styles.mainInputRow}>
                            <div
                                ref={editorRef}
                                className={styles.editableArea}
                                contentEditable={true}
                                onInput={handleInput}
                                onPaste={handlePaste}
                                onKeyDown={handleKeyDown}
                                placeholder="Задайте вопрос... (/ агент, @ знания, # промпт)"
                                role="textbox"
                                aria-multiline="true"
                            />
                        </div>
                        <div className={styles.toolbarRow}>
                            <Tooltip content="Прикрепить файл" position="top">
                                <button
                                    type="button"
                                    className={styles.toolbarButton}
                                    onClick={handleAttachClick}
                                    disabled={isLoading || isUploading}
                                    aria-label="Прикрепить файл"
                                    title="Прикрепить файл"
                                >
                                    {isUploading ? <Loader2 size={18} className="animate-spin" /> : <Paperclip size={18} />}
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
                            <Tooltip content={contextWindowTooltip} position="top">
                                <span
                                    className={styles.contextWindowIndicator}
                                    role="meter"
                                    aria-label={`Контекстное окно заполнено примерно на ${contextUsagePercent}%`}
                                    aria-valuemin={0}
                                    aria-valuemax={100}
                                    aria-valuenow={contextUsagePercent}
                                    aria-valuetext={`Примерно ${estimatedContextTokens} из ${contextWindowLimit} токенов ввода`}
                                    style={contextWindowStyle}
                                >
                                    <span className={styles.contextWindowValue}>{contextUsagePercent}%</span>
                                </span>
                            </Tooltip>
                            {showCharacterCount && (
                                <span
                                    className={`${styles.characterCounter} ${isOverLimit ? styles.characterCounterError : ''}`}
                                    aria-live="polite"
                                >
                                    {inputLength}/{queryLimit}
                                </span>
                            )}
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
                                    {isStreaming ? <Square size={18} fill="currentColor" /> : <Send size={18} />}
                                </button>
                            </Tooltip>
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
                        prompts={promptState.filteredPrompts}
                        activeIndex={promptState.activeIndex}
                        insertMode={promptState.insertMode}
                        quickFilter={promptState.quickFilter}
                        onInsertModeChange={promptState.setInsertMode}
                        onQuickFilterChange={promptState.setQuickFilter}
                        onSelectPrompt={promptState.selectPrompt}
                    />
                )}
            </form>

            <PromptVariableDialog
                prompt={promptDialog.prompt}
                variables={promptDialog.variables}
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
