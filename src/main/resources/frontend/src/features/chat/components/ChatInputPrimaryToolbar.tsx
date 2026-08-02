import { FC } from 'react';
import type { KeyboardEvent as ReactKeyboardEvent } from 'react';
import { Bot, Library, Loader2, MessageCircle, Plus } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import { ChatInteractionMode } from '@/types';
import styles from './ChatInput.module.css';

interface ChatInputPrimaryToolbarProps {
    interactionMode: ChatInteractionMode;
    toggleInteractionMode: () => void;
    isLoading: boolean;
    isUploading: boolean;
    isAgentMenuOpen: boolean;
    openAgentMenu: () => void;
    openPromptMenu: () => void;
    handleAttachClick: () => void;
}

const activateButtonAction = (
    event: ReactKeyboardEvent<HTMLButtonElement>,
    action: () => void
) => {
    if (event.key !== 'Enter' && event.key !== ' ' && event.key !== 'Space' && event.key !== 'Spacebar') {
        return;
    }

    event.preventDefault();
    action();
};

export const ChatInputPrimaryToolbar: FC<ChatInputPrimaryToolbarProps> = ({
    interactionMode,
    toggleInteractionMode,
    isLoading,
    isUploading,
    isAgentMenuOpen,
    openAgentMenu,
    openPromptMenu,
    handleAttachClick,
}) => (
    <>
        <Tooltip
            content={interactionMode === 'CHAT' ? 'Режим чата' : 'Агентский режим'}
            position="top"
        >
            <button
                type="button"
                className={`${styles.modeToggleButton} ${interactionMode === 'AGENT' ? styles.modeToggleButtonActive : ''}`}
                onClick={toggleInteractionMode}
                onKeyDown={(event) => activateButtonAction(event, toggleInteractionMode)}
                disabled={isLoading}
                data-testid="chat-mode-agent"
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
                className={`${styles.toolbarButton} ${isAgentMenuOpen ? styles.toolbarButtonActive : ''}`}
                aria-label="Вызвать агента"
                title="Вызвать агента"
                aria-haspopup="menu"
                aria-expanded={isAgentMenuOpen}
                onClick={openAgentMenu}
                onKeyDown={(event) => activateButtonAction(event, openAgentMenu)}
                disabled={isLoading}
            >
                <span className={styles.agentInvokeIcon} aria-hidden="true">@</span>
            </button>
        </Tooltip>
        <Tooltip content="Вставить промпт" position="top">
            <button
                type="button"
                className={styles.toolbarButton}
                onClick={openPromptMenu}
                onKeyDown={(event) => activateButtonAction(event, openPromptMenu)}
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
                onKeyDown={(event) => activateButtonAction(event, handleAttachClick)}
                disabled={isLoading || isUploading}
                data-testid="chat-upload"
                aria-label="Прикрепить файл"
                title="Прикрепить файл"
            >
                {isUploading ? <Loader2 size={18} className="animate-spin" /> : <Plus size={18} />}
            </button>
        </Tooltip>
    </>
);
