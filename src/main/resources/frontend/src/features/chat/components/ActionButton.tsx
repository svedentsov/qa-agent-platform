import React, { FC, ReactNode, useRef } from 'react';
import { Tooltip } from '../../../components/Tooltip';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './ChatMessage.module.css';

/**
 * @interface ActionButtonProps
 * @description Пропсы для переиспользуемой кнопки действия.
 */
interface ActionButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** @param {ReactNode} children - Иконка или содержимое кнопки. */
  children: ReactNode;
  /** @param {string} tooltip - Текст всплывающей подсказки. */
  tooltip: string;
}

/**
 * Атомарный компонент для кнопок действий над сообщением с иконкой.
 * Инкапсулирует логику суперэллипса и отображение всплывающей подсказки
 * с помощью архитектурно-правильного компонента Tooltip на базе React Portal.
 *
 * @param {ActionButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент кнопки.
 */
export const ActionButton: FC<ActionButtonProps> = ({ children, tooltip, ...props }) => {
    const buttonRef = useRef<HTMLButtonElement>(null);
    useSuperellipse(buttonRef);

    return (
        <Tooltip content={tooltip} position="bottom">
            <button ref={buttonRef} className={`${styles.actionButton} ${containerStyles.container}`} {...props}>
                {children}
            </button>
        </Tooltip>
    );
};
