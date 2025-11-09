import React from 'react';
import { ArrowDownCircle } from 'lucide-react';
import styles from './ScrollToBottomButton.module.css';

interface ScrollToBottomButtonProps {
    onClick: () => void;
}

/**
 * @description Кнопка для быстрой прокрутки к последнему сообщению в чате.
 * @param {ScrollToBottomButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ScrollToBottomButton: React.FC<ScrollToBottomButtonProps> = ({ onClick }) => {
    return (
        <button
            className={styles.scrollButton}
            onClick={onClick}
            title="Перейти к последнему сообщению"
        >
            <ArrowDownCircle size={20} />
        </button>
    );
};
