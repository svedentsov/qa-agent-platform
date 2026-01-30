import { useState, useRef, useLayoutEffect, useCallback, DependencyList } from 'react';

const SCROLL_THRESHOLD = 10;

export function useScrollManager(dependencies: DependencyList) {
    const containerRef = useRef<HTMLDivElement>(null);
    const messagesEndRef = useRef<HTMLDivElement>(null);
    const [isAtBottom, setIsAtBottom] = useState(true);
    const [showTopBorder, setShowTopBorder] = useState(false);
    const isScrollingRef = useRef(false);

    const messages = (dependencies[0] as any[]) || [];
    const prevMessagesLengthRef = useRef(0);
    const isInitialLoadRef = useRef(true);

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        const container = containerRef.current;
        if (!container) return;

        if (behavior === 'auto') {
            container.scrollTop = container.scrollHeight;
            return;
        }

        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });

            const timeout = behavior === 'smooth' ? 350 : 50;
            setTimeout(() => { isScrollingRef.current = false; }, timeout);
        }
    }, []);

    useLayoutEffect(() => {
        const container = containerRef.current;
        if (!container) return;

        const handleStateUpdate = () => {
            if (isScrollingRef.current) return;
            const { scrollHeight, scrollTop, clientHeight } = container;

            const isScrollable = scrollHeight > clientHeight;
            const isCurrentlyAtBottom = scrollHeight - scrollTop - clientHeight < SCROLL_THRESHOLD;

            setIsAtBottom(isCurrentlyAtBottom);
            setShowTopBorder(isScrollable && !isCurrentlyAtBottom);
        };

        const resizeObserver = new ResizeObserver(handleStateUpdate);
        resizeObserver.observe(container);
        container.addEventListener('scroll', handleStateUpdate, { passive: true });

        handleStateUpdate();

        return () => {
            if (container) {
                resizeObserver.unobserve(container);
                container.removeEventListener('scroll', handleStateUpdate);
            }
        };
    }, []);

    useLayoutEffect(() => {
        if (messages.length === 0) {
            isInitialLoadRef.current = true;
            prevMessagesLengthRef.current = 0;
            return;
        }

        const hasNewMessages = messages.length > prevMessagesLengthRef.current;

        if (hasNewMessages) {
            if (isInitialLoadRef.current) {
                isInitialLoadRef.current = false;
                scrollToBottom('auto');
            } else if (isAtBottom) {
                scrollToBottom('smooth');
            }
        }

        prevMessagesLengthRef.current = messages.length;
    }, [messages, isAtBottom, scrollToBottom]);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, showTopBorder, scrollToBottom };
}
