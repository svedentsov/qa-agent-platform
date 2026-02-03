import React, { FC } from 'react';
import { Send, Square, Paperclip, Loader2, Bot, Book, X, FileText } from 'lucide-react';
import { ScrollToBottomButton } from '../../../components/ScrollToBottomButton';
import { useChatInput } from '../hooks/useChatInput';
import { useStreamingStore } from '../../../state/streamingStore';
import { useOperationTimer } from '../../../hooks/useOperationTimer';
import { formatStopwatchTime } from '../../../utils/formatters';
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
        mentionState, knowledgeState
    } = useChatInput({ onSendMessage, onUpload, onClearSelection, selectedFileIds, isLoading, isUploading });

    const queryClient = useQueryClient();
    const filesData = queryClient.getQueryData<{content: FileDto[]}>(['files', 0, 20, {id:'createdAt', desc:true}, '']);
    const attachedFiles = (filesData?.content || []).filter(f => selectedFileIds.has(f.id));

    const activeStream = useStreamingStore(state => state.activeStreams.values().next().value);
    const elapsedTime = useOperationTimer(isLoading, activeStream?.startTime ?? null);

    return (
        <div className={`${styles.chatInputContainer} ${showTopBorder ? styles.showBorder : ''}`}>
            {showScrollButton && <ScrollToBottomButton onClick={onScrollToBottom} />}

            <form className={`${styles.chatInputForm} ${layoutMode === 'centered' ? styles.formCentered : ''}`} onSubmit={e => e.preventDefault()}>
                <div className={styles.inputRow}>
                    <div className={styles.inputWrapper}>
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
                                contentEditable={!isLoading}
                                onInput={handleInput}
                                onKeyDown={handleKeyDown}
                                placeholder="Задайте вопрос... (@ агент, # знания)"
                                role="textbox"
                                aria-multiline="true"
                            />

                            <button type="button" className={styles.attachButton} onClick={handleAttachClick} disabled={isLoading || isUploading}>
                                {isUploading ? <Loader2 size={20} className="animate-spin" /> : <Paperclip size={20} />}
                            </button>
                        </div>
                    </div>

                    <button
                        type="button"
                        onClick={isLoading ? onStopGenerating : submitMessage}
                        disabled={!isLoading && isSendDisabled}
                        className={`${styles.submitButton} ${isLoading ? styles.stopState : ''}`}
                    >
                        {isLoading ? (
                            <div className={styles.stopButtonContent}>
                                <Square size={16} fill="currentColor" />
                                <span className={styles.stopButtonTimer}>{formatStopwatchTime(elapsedTime)}</span>
                            </div>
                        ) : <Send size={20} />}
                    </button>
                </div>

                {mentionState.isOpen && (
                    <div className={styles.mentionMenu} role="menu">
                        {mentionState.filteredAgents.map((agent, idx) => (
                            <div key={agent.name} className={`${styles.mentionItem} ${idx === mentionState.activeIndex ? styles.active : ''}`} onClick={() => mentionState.selectAgent(agent)}>
                                <Bot className={styles.mentionItemIcon} />
                                <strong>{agent.name}</strong>
                            </div>
                        ))}
                    </div>
                )}
                {knowledgeState.isOpen && (
                    <div className={styles.mentionMenu} role="menu">
                        {knowledgeState.filteredPages.map((page, idx) => (
                            <div key={page.id} className={`${styles.mentionItem} ${idx === knowledgeState.activeIndex ? styles.active : ''}`} onClick={() => knowledgeState.selectPage(page)}>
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
