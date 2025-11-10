import React, { FC, ReactNode } from 'react';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatMessage.module.css';

/**
 * @interface ActionButtonProps
 * @description Пропсы для переиспользуемой кнопки действия в сообщениях чата.
 */
interface ActionButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  /** @param children - Иконка или содержимое кнопки. */
  children: ReactNode;
  /** @param tooltip - Текст всплывающей подсказки. */
  tooltip: string;
}

/**
 * Атомарный компонент для кнопок действий над сообщением.
 * Инкапсулирует отображение всплывающей подсказки с помощью архитектурно-правильного
 * компонента Tooltip на базе React Portal, решая проблемы с z-index и overflow.
 *
 * @param {ActionButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент кнопки.
 */
export const ActionButton: FC<ActionButtonProps> = ({ children, tooltip, ...props }) => {
    return (
        <Tooltip content={tooltip} position="top">
            <button className={styles.actionButton} {...props}>
                {children}
            </button>
        </Tooltip>
    );
};
