import React, { FC, ReactNode } from 'react';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatMessage.module.css';

interface ActionButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  children: ReactNode;
  tooltip: string;
}

export const ActionButton: FC<ActionButtonProps> = ({ children, tooltip, ...props }) => {
    return (
        <Tooltip content={tooltip} position="top">
            <button className={styles.actionButton} {...props}>
                {children}
            </button>
        </Tooltip>
    );
};
