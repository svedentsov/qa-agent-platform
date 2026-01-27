import { useState, useRef, useEffect, ChangeEvent, KeyboardEvent, RefObject } from 'react';
import toast from 'react-hot-toast';

const MAX_FILE_SIZE_MB = 10;

/**
 * @interface UseChatInputProps
 * @description Параметры для хука управления вводом чата.
 */
interface UseChatInputProps {
    /** @param onSendMessage - Функция отправки текстового сообщения. */
    onSendMessage: (text: string, fileIds?: string[]) => void;
    /** @param onUpload - Функция загрузки файла. */
    onUpload: (file: File) => void;
    /** @param onClearSelection - Функция очистки выбранных файлов. */
    onClearSelection: () => void;
    /** @param selectedFileIds - Множество ID уже выбранных файлов. */
    selectedFileIds: Set<string>;
    /** @param isLoading - Флаг процесса генерации ответа AI. */
    isLoading: boolean;
    /** @param isUploading - Флаг процесса загрузки файлов. */
    isUploading: boolean;
}

/**
 * @interface UseChatInputReturn
 * @description Возвращаемое значение хука useChatInput.
 */
interface UseChatInputReturn {
    inputText: string;
    setInputText: (text: string) => void;
    textareaRef: RefObject<HTMLTextAreaElement>;
    fileInputRef: RefObject<HTMLInputElement>;
    isSendDisabled: boolean;
    handleFileInputChange: (e: ChangeEvent<HTMLInputElement>) => void;
    handleAttachClick: () => void;
    submitMessage: () => void;
    handleKeyDown: (e: KeyboardEvent<HTMLTextAreaElement>) => void;
}

/**
 * Хук, инкапсулирующий логику работы поля ввода чата.
 * Управляет состоянием текста, автоматическим изменением высоты и фокусировкой.
 */
export const useChatInput = ({
    onSendMessage,
    onUpload,
    onClearSelection,
    selectedFileIds,
    isLoading,
    isUploading
}: UseChatInputProps): UseChatInputReturn => {
    const [inputText, setInputText] = useState('');
    const textareaRef = useRef<HTMLTextAreaElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);

    /**
     * Эффект автоматической фокусировки при монтировании.
     * Запускается каждый раз, когда компонент пересоздается (например, при смене sessionId).
     */
    useEffect(() => {
        // Небольшая задержка гарантирует, что DOM полностью готов и элементы не скрыты
        const timer = setTimeout(() => {
            if (textareaRef.current && !isLoading && !isUploading) {
                textareaRef.current.focus();
            }
        }, 50);
        return () => clearTimeout(timer);
    }, [isLoading, isUploading]);

    /**
     * Эффект автоматического изменения высоты текстового поля под контент.
     */
    useEffect(() => {
        const textarea = textareaRef.current;
        if (textarea) {
            textarea.style.height = 'auto';
            textarea.style.height = `${Math.min(textarea.scrollHeight, 320)}px`;
        }
    }, [inputText]);

    const isSendDisabled = (!inputText.trim() && selectedFileIds.size === 0) || isLoading || isUploading;

    const handleFileInputChange = (event: ChangeEvent<HTMLInputElement>) => {
        const file = event.target.files?.[0];
        if (file) {
            if (file.size > MAX_FILE_SIZE_MB * 1024 * 1024) {
                toast.error(`Файл слишком большой. Лимит: ${MAX_FILE_SIZE_MB} МБ.`);
            } else {
                onUpload(file);
            }
            event.target.value = '';
        }
    };

    const handleAttachClick = () => {
        fileInputRef.current?.click();
    };

    const submitMessage = () => {
        if (!isSendDisabled) {
            onSendMessage(inputText, Array.from(selectedFileIds));
            setInputText('');
            onClearSelection();
            if (textareaRef.current) {
                textareaRef.current.style.height = 'auto';
                textareaRef.current.focus();
            }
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
        handleFileInputChange,
        handleAttachClick,
        submitMessage,
        handleKeyDown
    };
};
