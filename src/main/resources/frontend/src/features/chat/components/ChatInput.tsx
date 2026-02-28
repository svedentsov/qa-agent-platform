import React, { FC, useEffect } from 'react';
import { Send, Square, Paperclip, Loader2, Bot, Book, X, FileText, AtSign } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { Tooltip } from '../../../components/Tooltip';
import { useChatInput } from '../hooks/useChatInput';
import { useQueryClient } from '@tanstack/react-query';
import { FileDto } from '@/types';
import styles from './ChatInput.module.css';

interface ChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[]) => void;
    onStopGenerating: () => void;
    onUpload: (file: File) => void;
    isLoading: boolean;
    isUploading: boolean;
    showScrollButton: boolean;
    showTopBorder: boolean;
    onScrollToBottom: () => void;
    selectedFileIds: Set<string>;
    onClearSelection: () => void;
    layoutMode: 'full' | 'centered';
}

export const ChatInput: FC<ChatInputProps> = (props) => {
    const {
        onSendMessage, onStopGenerating, onUpload, isLoading, isUploading,
        showScrollButton, showTopBorder, onScrollToBottom, selectedFileIds,
        onClearSelection, layoutMode
    } = props;

    const {
        editorRef, fileInputRef, isSendDisabled,
        handleAttachClick, handleInput, handleKeyDown, submitMessage,
        mentionState, knowledgeState, toggleKnowledgeMenu
    } = useChatInput({ onSendMessage, onUpload, onClearSelection, selectedFileIds, isLoading, isUploading });

    const queryClient = useQueryClient();
    const filesData = queryClient.getQueryData<{content: FileDto[]}>(['files', 0, 20, {id:'createdAt', desc:true}, '']);
    const attachedFiles = (filesData?.content || []).filter(f => selectedFileIds.has(f.id));

    // Устанавливаем фокус на поле ввода при монтировании компонента (открытие/создание чата)
    useEffect(() => {
        editorRef.current?.focus();
    }, []);

    return (
        <div className={`${styles.chatInputContainer} ${showTopBorder ? styles.showBorder : ''}`}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form className={`${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`} onSubmit={e => e.preventDefault()}>
                <div className={styles.inputRow}>
                    <div className={styles.inputWrapper} onClick={() => editorRef.current?.focus()}>
                        {attachedFiles.length > 0 && (
                            <div className={styles.filePillsContainer}>
                                {attachedFiles.map(file => (
                                    <div key={file.id} className={styles.filePill}>
                                        <FileText size={14} />
                                        <span className={styles.attachmentName}>{file.fileName}</span>
                                        <button type="button" className={styles.removeAttachmentButton} onClick={() => onClearSelection()}><X size={14}/></button>
                                    </div>
                                ))}
                            </div>
                        )}

                        <div className={styles.mainInputRow}>
                            <div
                                ref={editorRef}
                                className={styles.editableArea}
                                contentEditable={true}
                                onInput={handleInput}
                                onKeyDown={handleKeyDown}
                                placeholder="Задайте вопрос... (/ агент, @ знания)"
                                role="textbox"
                                aria-multiline="true"
                            />
                        </div>
                        <div className={styles.toolbarRow}>
                            <Tooltip content="Прикрепить файл" position="top">
                                <button type="button" className={styles.toolbarButton} onClick={handleAttachClick} disabled={isLoading || isUploading}>
                                    {isUploading ? <Loader2 size={18} className="animate-spin" /> : <Paperclip size={18} />}
                                </button>
                            </Tooltip>
                            <Tooltip content="Упомянуть источник знаний" position="top">
                                <button
                                    type="button"
                                    className={styles.toolbarButton}
                                    onClick={() => {
                                        const editor = editorRef.current;
                                        if (!editor) return;

                                        // Если меню открыто - удаляем символ @ и закрываем меню
                                        if (knowledgeState.isOpen) {
                                            const text = editor.innerText;
                                            const lastAtIndex = text.lastIndexOf('@');
                                            if (lastAtIndex !== -1) {
                                                // Удаляем последний символ @
                                                editor.innerText = text.slice(0, lastAtIndex) + text.slice(lastAtIndex + 1);
                                                // Устанавливаем курсор на место удаленного символа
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

                                        // Если меню закрыто - вставляем @ и открываем меню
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
                            <div className={styles.toolbarSpacer} />
                            <Tooltip
                                content={
                                    isLoading ? "Остановить генерацию" : (
                                        <div className={styles.submitTooltip}>
                                            <span>Отправить запрос (Enter)</span>
                                            <span>Новая строка (Shift + Enter)</span>
                                        </div>
                                    )
                                }
                                position="top"
                            >
                                <button
                                    type="button"
                                    onClick={isLoading ? onStopGenerating : submitMessage}
                                    disabled={!isLoading && isSendDisabled}
                                    className={styles.submitButton}
                                >
                                    {isLoading ? <Square size={18} fill="currentColor" /> : <Send size={18} />}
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
                                onClick={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
                                    mentionState.selectAgent(agent);
                                }}
                                onMouseDown={(e) => {
                                    e.preventDefault();
                                    e.stopPropagation();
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
            </form>

            <input type="file" ref={fileInputRef} onChange={(e) => {
                const file = e.target.files?.[0];
                if (file) onUpload(file);
                e.target.value = '';
            }} style={{ display: 'none' }} />
        </div>
    );
};
