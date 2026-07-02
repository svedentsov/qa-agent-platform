import { FC, ReactNode } from 'react';
import type { KeyboardEvent as ReactKeyboardEvent } from 'react';
import { CornerDownLeft, Square } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatInput.module.css';

interface ChatInputSubmitButtonProps {
    isStreaming: boolean;
    isSendDisabled: boolean;
    submitTooltipContent: ReactNode;
    handlePrimaryActionClick: () => void;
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

export const ChatInputSubmitButton: FC<ChatInputSubmitButtonProps> = ({
    isStreaming,
    isSendDisabled,
    submitTooltipContent,
    handlePrimaryActionClick,
}) => (
    <div className={styles.submitButtonSlot}>
        <Tooltip
            content={submitTooltipContent}
            position="top"
        >
            <button
                type="button"
                onClick={handlePrimaryActionClick}
                onKeyDown={(event) => activateButtonAction(event, handlePrimaryActionClick)}
                disabled={!isStreaming && isSendDisabled}
                className={styles.submitButton}
                aria-label={isStreaming ? 'Остановить генерацию' : 'Отправить запрос'}
                title={typeof submitTooltipContent === 'string' ? submitTooltipContent : 'Отправить запрос'}
            >
                {isStreaming ? (
                    <>
                        <Square size={16} fill="currentColor" />
                        <span className={styles.submitButtonLabel}>Стоп</span>
                    </>
                ) : (
                    <>
                        <span className={styles.submitButtonLabel}>Отправить</span>
                        <CornerDownLeft size={16} aria-hidden="true" />
                    </>
                )}
            </button>
        </Tooltip>
    </div>
);
