import React, { useRef, FC, HTMLAttributes, ReactNode } from 'react';
import { useSuperellipse } from '../hooks/useSuperellipse';
import styles from './SuperellipseContainer.module.css';

/**
 * @interface SuperellipseContainerProps
 * @description Пропсы для компонента-обертки SuperellipseContainer.
 */
interface SuperellipseContainerProps extends HTMLAttributes<HTMLDivElement> {
    children: ReactNode;
}

/**
 * @description Компонент-обертка, который применяет к своим дочерним элементам
 * маску в виде суперэллипса. Он также имитирует рамку (border) с помощью
 * `box-shadow`, так как `clip-path` обрезает и ее.
 * @param {SuperellipseContainerProps} props - Пропсы компонента.
 */
export const SuperellipseContainer: FC<SuperellipseContainerProps> = ({ children, className, ...props }) => {
    const containerRef = useRef<HTMLDivElement>(null);
    useSuperellipse(containerRef);

    return (
        <div ref={containerRef} className={`${styles.container} ${className || ''}`} {...props}>
            {children}
        </div>
    );
};
