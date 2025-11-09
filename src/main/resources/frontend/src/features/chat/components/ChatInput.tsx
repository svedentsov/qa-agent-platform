import React, { useState, useRef, useEffect, FC, FormEvent, KeyboardEvent, ChangeEvent } from 'react';
import toast from 'react-hot-toast';
import { Send, Square, Plus, X, FileText, Loader } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { ContentLayout } from '../../../state/useThemeStore';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import { useStreamingStore } from '../../../state/streamingStore';
import { useOperationTimer } from '../../../hooks/useOperationTimer';
import { formatStopwatchTime } from '../../../utils/formatters';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './ChatInput.module.css';

/**
 * @interface ChatInputProps
 * @description Пропсы для компонента ChatInput.
 */
interface ChatInputProps {
  /** @param onSendMessage - Колбэк для отправки сообщения. */
  onSendMessage: (text: string, fileIds?: string[]) => void;
  /** @param onStopGenerating - Колбэк для остановки генерации. */
  onStopGenerating: () => void;
  /** @param onUpload - Колбэк для загрузки файла. */
  onUpload: (file: File) => void;
  /** @param isLoading - Флаг, указывающий на процесс генерации ответа. */
  isLoading: boolean;
  /** @param isUploading - Флаг, указывающий на процесс загрузки файла. */
  isUploading: boolean;
  /** @param showScrollButton - Флаг для отображения кнопки прокрутки вниз. */
  showScrollButton: boolean;
  /** @param onScrollToBottom - Колбэк для прокрутки к последнему сообщению. */
  onScrollToBottom: () => void;
  /** @param selectedFileIds - Set с ID выбранных для контекста файлов. */
  selectedFileIds: Set<string>;
  /** @param onClearSelection - Колбэк для очистки выбора файлов. */
  onClearSelection: () => void;
  /** @param layoutMode - Режим отображения макета ('full' или 'centered'). */
  layoutMode: ContentLayout;
}

const MAX_FILE_SIZE_MB = 10;

/**
 * Презентационный компонент ввода для чата.
 * Форма скругления всех элементов управляется хуком `useSuperellipse`.
 * @param {ChatInputProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ChatInput: FC<ChatInputProps> = ({
  onSendMessage, onStopGenerating, onUpload, isLoading, isUploading, showScrollButton, onScrollToBottom, selectedFileIds, onClearSelection, layoutMode
}) => {
  const [inputText, setInputText] = useState('');
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const inputWrapperRef = useRef<HTMLDivElement>(null);
  const submitButtonRef = useRef<HTMLButtonElement>(null);

  useSuperellipse(inputWrapperRef);
  useSuperellipse(submitButtonRef);

  const activeStream = useStreamingStore(state => state.activeStreams.values().next().value);
  const elapsedTime = useOperationTimer(isLoading, activeStream?.startTime ?? null);

  const isSendDisabled = (!inputText.trim() && selectedFileIds.size === 0) || isLoading || isUploading;

  useEffect(() => {
    const textarea = textareaRef.current;
    if (textarea) {
      textarea.style.height = 'auto';
      textarea.style.height = `${textarea.scrollHeight}px`;
    }
  }, [inputText]);

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    if (file) {
      if (file.size > MAX_FILE_SIZE_MB * 1024 * 1024) {
        toast.error(`Файл слишком большой. Максимальный размер: ${MAX_FILE_SIZE_MB} МБ.`);
        return;
      }
      onUpload(file);
    }
    if(event.target) {
      event.target.value = '';
    }
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!isSendDisabled) {
      onSendMessage(inputText, Array.from(selectedFileIds));
      setInputText('');
      onClearSelection();
    }
  };

  const handleKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey && !isSendDisabled) {
      e.preventDefault();
      handleSubmit(e as unknown as FormEvent);
    }
  };

  const formClassName = `${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`;

  return (
    <div className={styles.chatInputContainer}>
      {showScrollButton && <ScrollToBottomButton onClick={() => onScrollToBottom()} />}
      <form onSubmit={handleSubmit} className={formClassName}>
        {selectedFileIds.size > 0 && (
            <div className={styles.attachmentPill}>
                <FileText size={16} />
                <span className={styles.attachmentName}>
                    Прикреплено файлов: {selectedFileIds.size}
                </span>
                <button type="button" className={styles.removeAttachmentButton} onClick={onClearSelection} aria-label="Очистить выбор файлов">
                    <X size={14} />
                </button>
            </div>
        )}
        <div className={styles.inputRow}>
          <input
            type="file" ref={fileInputRef} onChange={handleFileChange}
            accept=".txt,.md,.json,.java,.log,.xml,.yaml,.yml" style={{ display: 'none' }}
            disabled={isLoading || isUploading}
          />
          <div ref={inputWrapperRef} className={`${styles.inputWrapper} ${containerStyles.container}`}>
            <button
              type="button"
              className={styles.attachButton}
              onClick={() => fileInputRef.current?.click()}
              disabled={isLoading || isUploading}
              aria-label={isUploading ? "Загрузка файла..." : "Прикрепить файл"}
            >
              {isUploading ? <Loader size={16} className={styles.uploadSpinner} /> : <Plus size={20} />}
            </button>
            <textarea
              ref={textareaRef} value={inputText} onChange={(e) => setInputText(e.target.value)}
              onKeyDown={handleKeyDown} placeholder={selectedFileIds.size > 0 ? "Опишите, что сделать с файлом(ами)..." : "Спросите что-нибудь..."}
              className={styles.textarea} rows={1} aria-label="Поле для ввода сообщения"
            />
            <button
              ref={submitButtonRef}
              type={isLoading ? 'button' : 'submit'}
              onClick={isLoading ? onStopGenerating : undefined}
              disabled={isSendDisabled && !isLoading}
              className={`${styles.submitButton} ${containerStyles.container} ${isLoading ? styles.stopState : ''}`}
              aria-label={isLoading ? "Остановить генерацию" : "Отправить сообщение"}
            >
              {isLoading ? (
                <div className={styles.stopButtonContent}>
                  <Square size={16} />
                  <span className={styles.stopButtonTimer}>{formatStopwatchTime(elapsedTime)}</span>
                </div>
              ) : (
                <Send size={20} />
              )}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
};
