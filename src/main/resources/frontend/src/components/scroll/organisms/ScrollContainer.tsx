import React, { useRef, useEffect, HTMLAttributes, forwardRef } from 'react';

interface ScrollContainerProps extends HTMLAttributes<HTMLDivElement> {
    children: React.ReactNode;
    scrollRight?: boolean;
}

export const ScrollContainer = forwardRef<HTMLDivElement, ScrollContainerProps>(({ 
    children, 
    scrollRight = false,
    className = '',
    ...props 
}, ref) => {
    const innerRef = useRef<HTMLDivElement>(null);

    useEffect(() => {
        if (!scrollRight) return;
        
        const timer = setTimeout(() => {
            const container = innerRef.current;
            if (container) {
                container.scrollLeft = container.scrollWidth;
            }
        }, 0);

        return () => clearTimeout(timer);
    }, [scrollRight]);

    const handleRef = (el: HTMLDivElement | null) => {
        innerRef.current = el;
        if (typeof ref === 'function') {
            ref(el);
        } else if (ref) {
            ref.current = el;
        }
    };

    return (
        <div 
            ref={handleRef}
            className={className}
            {...props}
        >
            {children}
        </div>
    );
});