import React, { FC, ReactNode } from 'react';
import { Tooltip } from '../../../components/Tooltip';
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
 * Инкапсулирует отображение всплывающей подсказки
 * с помощью архитектурно-правильного компонента Tooltip на базе React Portal.
 *
 * @param {ActionButtonProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент кнопки.
 */
export const ActionButton: FC<ActionButtonProps> = ({ children, tooltip, ...props }) => {
    return (
        <Tooltip content={tooltip} position="bottom">
            <button className={styles.actionButton} {...props}>
                {children}
            </button>
        </Tooltip>
    );
};
