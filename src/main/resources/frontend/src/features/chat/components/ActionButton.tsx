import React, { FC, ReactNode } from 'react';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatMessage.module.css';

interface ActionButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  children: ReactNode;
  tooltip: string;
}

export const ActionButton: FC<ActionButtonProps> = ({ children, tooltip, className, type = 'button', ...props }) => {
    return (
        <Tooltip content={tooltip} position="bottom">
            <button
                {...props}
                type={type}
                data-button-height="auto"
                data-button-width="auto"
                className={[styles.actionButton, className].filter(Boolean).join(' ')}
            >
                {children}
            </button>
        </Tooltip>
    );
};
