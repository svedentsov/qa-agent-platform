import React, { FC } from 'react';
import { Send, Square, Paperclip, Loader2 } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { ContentLayout } from '../../../state/useThemeStore';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { AttachmentPreview } from './AttachmentPreview';
import { useStreamingStore } from '../../../state/streamingStore';
import { useOperationTimer } from '../../../hooks/useOperationTimer';
import { formatStopwatchTime } from '../../../utils/formatters';
import styles from './ChatInput.module.css';

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[]) => void;
    onStopGenerating: () => void;
    onUpload: (file: File) => void;
    isLoading: boolean;
    isUploading: boolean;
    showScrollButton: boolean;
    showTopBorder: boolean;
    onScrollToBottom: () => void;
    selectedFileIds: Set<string>;
    onClearSelection: () => void;
    layoutMode: ContentLayout;
}

/**
 * Презентационный компонент поля ввода чата.
 * Использует композицию хуков и атомарных компонентов для чистоты кода.
 */
export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        showScrollButton, showTopBorder, onScrollToBottom, selectedFileIds,
        onClearSelection, layoutMode
    } = props;

    // Логика ввода вынесена в хук
    const {
        inputText,
        setInputText,
        textareaRef,
        fileInputRef,
        isSendDisabled,
        handleFileInputChange,
        handleAttachClick,
        submitMessage,
        handleKeyDown
    } = useChatInput({
        onSendMessage,
        onUpload,
        onClearSelection,
        selectedFileIds,
        isLoading,
        isUploading
    });

    // Логика таймера
    const activeStream = useStreamingStore(state => state.activeStreams.values().next().value);
    const elapsedTime = useOperationTimer(isLoading, activeStream?.startTime ?? null);

    const containerClasses = `${styles.chatInputContainer} ${showTopBorder ? styles.showBorder : ''}`;
    const formClasses = `${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`;
    const submitBtnClasses = `${styles.submitButton} ${isLoading ? styles.stopState : ''} ${isLoading ? styles.pulsing : ''}`;

    const sendTooltipContent = (
        <div style={{ textAlign: 'center', lineHeight: '1.4' }}>
            Отправить сообщение (Enter)
            <div style={{ opacity: 0.7, fontSize: '0.85em', marginTop: '2px' }}>
                Новая строка (Shift + Enter)
            </div>
        </div>
    );

    return (
        <div className={containerClasses}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form
                className={formClasses}
                onSubmit={(e) => { e.preventDefault(); submitMessage(); }}
            >
                <AttachmentPreview count={selectedFileIds.size} onClear={onClearSelection} />

                <div className={styles.inputRow}>
                    <div className={styles.inputWrapper}>
                        <textarea
                            ref={textareaRef}
                            value={inputText}
                            onChange={(e) => setInputText(e.target.value)}
                            onKeyDown={handleKeyDown}
                            placeholder={selectedFileIds.size > 0 ? "Добавьте сообщение к файлам..." : "Введите сообщение..."}
                            className={`${styles.textarea} customScrollbar`}
                            rows={1}
                            aria-label="Ввод сообщения"
                            disabled={isLoading}
                        />

                        <Tooltip content="Прикрепить файл" position="top">
                            <button
                                type="button"
                                className={styles.attachButton}
                                onClick={handleAttachClick}
                                disabled={isLoading || isUploading}
                                aria-label="Прикрепить файл"
                            >
                                {isUploading ? (
                                    <Loader2 size={20} className={styles.uploadSpinner} />
                                ) : (
                                    <Paperclip size={20} />
                                )}
                            </button>
                        </Tooltip>
                    </div>

                    <Tooltip
                        content={isLoading ? "Остановить" : sendTooltipContent}
                        position="top"
                    >
                        <button
                            type="button"
                            onClick={isLoading ? onStopGenerating : submitMessage}
                            disabled={!isLoading && isSendDisabled}
                            className={submitBtnClasses}
                            aria-label={isLoading ? "Остановить генерацию" : "Отправить сообщение"}
                        >
                            {isLoading ? (
                                <div className={styles.stopButtonContent}>
                                    <Square size={16} fill="currentColor" />
                                    <span className={styles.stopButtonTimer}>
                                        {formatStopwatchTime(elapsedTime)}
                                    </span>
                                </div>
                            ) : (
                                <Send size={20} />
                            )}
                        </button>
                    </Tooltip>
                </div>
            </form>

            <input
                type="file"
                ref={fileInputRef}
                onChange={handleFileInputChange}
                accept=".txt,.md,.json,.java,.log,.xml,.yaml,.yml,.pdf,.docx,.doc"
                style={{ display: 'none' }}
                disabled={isLoading || isUploading}
                aria-hidden="true"
            />
        </div>
    );
};
