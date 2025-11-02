import React, { useRef } from 'react';
import { ArrowDownCircle } from 'lucide-react';
import { useSuperellipse } from '../hooks/useSuperellipse';
import containerStyles from './SuperellipseContainer.module.css';
import styles from './ScrollToBottomButton.module.css';

interface ScrollToBottomButtonProps {
    onClick: () => void;
}

/**
 * @description Кнопка для быстрой прокрутки к последнему сообщению в чате.
 * Форма скругления управляется хуком `useSuperellipse`.
 * @param {ScrollToBottomButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const ScrollToBottomButton: React.FC<ScrollToBottomButtonProps> = ({ onClick }) => {
    const buttonRef = useRef<HTMLButtonElement>(null);
    useSuperellipse(buttonRef);

    return (
        <button
            ref={buttonRef}
            className={`${styles.scrollButton} ${containerStyles.container}`}
            onClick={onClick}
            title="Перейти к последнему сообщению"
        >
            <ArrowDownCircle size={20} />
        </button>
    );
};
