import React, { FC, useRef, ChangeEvent, KeyboardEvent } from 'react';
import toast from 'react-hot-toast';
import { Send, Square, Paperclip, X, FileText, Loader2 } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { ContentLayout } from '../../../state/useThemeStore';
import { useStreamingStore } from '../../../state/streamingStore';
import { useOperationTimer } from '../../../hooks/useOperationTimer';
import { formatStopwatchTime } from '../../../utils/formatters';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatInput.module.css';

// --- Constants ---
const MAX_FILE_SIZE_MB = 10;

// --- Types ---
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
 * Custom Hook: Управление логикой ввода и авто-ресайзом
 */
const useChatInputLogic = (
    onSendMessage: (text: string, fileIds?: string[]) => void,
    selectedFileIds: Set<string>,
    onClearSelection: () => void,
    isLoading: boolean,
    isUploading: boolean
) => {
    const [inputText, setInputText] = React.useState('');
    const textareaRef = useRef<HTMLTextAreaElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);

    // Авто-ресайз textarea
    React.useEffect(() => {
        const textarea = textareaRef.current;
        if (textarea) {
            textarea.style.height = 'auto';
            textarea.style.height = `${Math.min(textarea.scrollHeight, 200)}px`; // Max height limit
        }
    }, [inputText]);

    const isSendDisabled = (!inputText.trim() && selectedFileIds.size === 0) || isLoading || isUploading;

    const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
        const file = event.target.files?.[0];
        if (file) {
            if (file.size > MAX_FILE_SIZE_MB * 1024 * 1024) {
                toast.error(`Файл слишком большой. Лимит: ${MAX_FILE_SIZE_MB} МБ.`);
                return;
            }
            // Возвращаем файл для обработки родителем
            return file;
        }
        return null;
    };

    const submitMessage = () => {
        if (!isSendDisabled) {
            onSendMessage(inputText, Array.from(selectedFileIds));
            setInputText('');
            onClearSelection();
            // Сброс высоты после отправки
            if (textareaRef.current) textareaRef.current.style.height = 'auto';
        }
    };

    const handleKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            submitMessage();
        }
    };

    return {
        inputText,
        setInputText,
        textareaRef,
        fileInputRef,
        isSendDisabled,
        handleFileChange,
        submitMessage,
        handleKeyDown
    };
};

/**
 * Презентационный компонент поля ввода чата.
 * Отвечает за отображение интерфейса, делегируя логику хуку.
 */
export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        showScrollButton, showTopBorder, onScrollToBottom, selectedFileIds,
        onClearSelection, layoutMode
    } = props;

    const {
        inputText, setInputText, textareaRef, fileInputRef, isSendDisabled,
        handleFileChange, submitMessage, handleKeyDown
    } = useChatInputLogic(onSendMessage, selectedFileIds, onClearSelection, isLoading, isUploading);

    // Подключаем таймер только для UI отображения
    const activeStream = useStreamingStore(state => state.activeStreams.values().next().value);
    const elapsedTime = useOperationTimer(isLoading, activeStream?.startTime ?? null);

    const containerClasses = `${styles.chatInputContainer} ${showTopBorder ? styles.showBorder : ''}`;
    const formClasses = `${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`;
    const submitBtnClasses = `${styles.submitButton} ${isLoading ? styles.stopState : ''} ${isLoading ? styles.pulsing : ''}`;

    const onFileInputChange = (e: ChangeEvent<HTMLInputElement>) => {
        const file = handleFileChange(e);
        if (file) onUpload(file);
        e.target.value = ''; // Сброс value, чтобы можно было выбрать тот же файл
    };

    return (
        <div className={containerClasses}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form
                className={formClasses}
                onSubmit={(e) => { e.preventDefault(); submitMessage(); }}
            >
                {selectedFileIds.size > 0 && (
                    <div className={styles.attachmentPill} role="group" aria-label="Прикрепленные файлы">
                        <FileText size={16} aria-hidden="true" />
                        <span className={styles.attachmentName}>
                            Прикреплено файлов: {selectedFileIds.size}
                        </span>
                        <button
                            type="button"
                            className={styles.removeAttachmentButton}
                            onClick={onClearSelection}
                            aria-label="Удалить все прикрепленные файлы"
                        >
                            <X size={14} />
                        </button>
                    </div>
                )}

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
                                onClick={() => fileInputRef.current?.click()}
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

                    <Tooltip content={isLoading ? "Остановить" : "Отправить"} position="top">
                        <button
                            type="button" // Используем button для явного контроля через onClick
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
                onChange={onFileInputChange}
                accept=".txt,.md,.json,.java,.log,.xml,.yaml,.yml"
                style={{ display: 'none' }}
                disabled={isLoading || isUploading}
                aria-hidden="true"
            />
        </div>
    );
};
