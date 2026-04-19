import { useEffect, useRef } from 'react';

export function useAutoScrollRight() {
    const ref = useRef<HTMLDivElement>(null);

    useEffect(() => {
        if (!ref.current) return;

        const timer = setTimeout(() => {
            if (ref.current) {
                ref.current.scrollLeft = ref.current.scrollWidth;
            }
        }, 0);

        return () => clearTimeout(timer);
    }, []);

    return ref;
}