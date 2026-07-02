import { useState, useRef, useLayoutEffect, useCallback, DependencyList } from 'react';

const SCROLL_THRESHOLD = 10;
const SCROLL_PAGE_GUTTER = 32;
const SCROLL_PAGE_MIN_STEP = 240;

type ScrollDirection = 'up' | 'down';

interface ScrollState {
    isAtTop: boolean;
    isAtBottom: boolean;
    isScrollable: boolean;
}

interface ScrollToBottomOptions {
    stickToBottom?: boolean;
}

const getScrollState = (container: HTMLDivElement, scrollTopOverride?: number): ScrollState => {
    const maxScrollTop = Math.max(0, container.scrollHeight - container.clientHeight);
    const scrollTop = Math.max(0, Math.min(scrollTopOverride ?? container.scrollTop, maxScrollTop));
    const isScrollable = maxScrollTop > SCROLL_THRESHOLD;

    return {
        isScrollable,
        isAtTop: !isScrollable || scrollTop <= SCROLL_THRESHOLD,
        isAtBottom: !isScrollable || maxScrollTop - scrollTop < SCROLL_THRESHOLD,
    };
};

const scrollStatesEqual = (left: ScrollState, right: ScrollState) =>
    left.isAtTop === right.isAtTop
    && left.isAtBottom === right.isAtBottom
    && left.isScrollable === right.isScrollable;

export function useScrollManager(dependencies: DependencyList) {
    const containerRef = useRef<HTMLDivElement>(null);
    const messagesEndRef = useRef<HTMLDivElement>(null);
    const [scrollState, setScrollState] = useState<ScrollState>({
        isAtTop: true,
        isAtBottom: true,
        isScrollable: false,
    });
    const isScrollingRef = useRef(false);
    const shouldStickToBottomRef = useRef(false);

    const messages = Array.isArray(dependencies[0]) ? dependencies[0] : [];
    const isStreaming = Boolean(dependencies[1]);
    const prevMessagesLengthRef = useRef(0);
    const isInitialLoadRef = useRef(true);

    const updateScrollState = useCallback((container: HTMLDivElement, scrollTopOverride?: number) => {
        const nextState = getScrollState(container, scrollTopOverride);
        setScrollState(previousState => (
            scrollStatesEqual(previousState, nextState) ? previousState : nextState
        ));
        return nextState;
    }, []);

    const scrollContainerToBottom = useCallback((container: HTMLDivElement) => {
        container.scrollTop = container.scrollHeight;
        updateScrollState(container, Math.max(0, container.scrollHeight - container.clientHeight));
    }, [updateScrollState]);

    const scrollToBottom = useCallback((
        behavior: ScrollBehavior = 'smooth',
        options: ScrollToBottomOptions = {}
    ) => {
        const container = containerRef.current;
        if (!container) return;

        if (options.stickToBottom) {
            shouldStickToBottomRef.current = true;
        }

        if (behavior === 'auto') {
            scrollContainerToBottom(container);
            return;
        }

        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });

            const timeout = behavior === 'smooth' ? 350 : 50;
            setTimeout(() => {
                isScrollingRef.current = false;
                updateScrollState(container, Math.max(0, container.scrollHeight - container.clientHeight));
            }, timeout);
        }
    }, [scrollContainerToBottom, updateScrollState]);

    const scrollByPage = useCallback((direction: ScrollDirection, behavior: ScrollBehavior = 'smooth') => {
        const container = containerRef.current;

        if (!container) return;

        const maxScrollTop = Math.max(0, container.scrollHeight - container.clientHeight);

        if (maxScrollTop <= SCROLL_THRESHOLD) {
            updateScrollState(container);
            return;
        }

        const step = Math.max(SCROLL_PAGE_MIN_STEP, container.clientHeight - SCROLL_PAGE_GUTTER);
        const delta = direction === 'up' ? -step : step;
        const nextScrollTop = Math.max(0, Math.min(container.scrollTop + delta, maxScrollTop));

        if (typeof container.scrollTo === 'function') {
            container.scrollTo({ top: nextScrollTop, behavior });
        } else {
            container.scrollTop = nextScrollTop;
        }

        updateScrollState(container, nextScrollTop);
    }, [updateScrollState]);

    useLayoutEffect(() => {
        const container = containerRef.current;
        if (!container) return;

        const handleScrollUpdate = () => {
            if (isScrollingRef.current) return;
            const nextState = updateScrollState(container);

            if (shouldStickToBottomRef.current && !nextState.isAtBottom) {
                shouldStickToBottomRef.current = false;
            }
        };

        const handleResizeUpdate = () => {
            if (isScrollingRef.current) return;

            if (isStreaming && shouldStickToBottomRef.current) {
                scrollContainerToBottom(container);
                return;
            }

            updateScrollState(container);
        };

        const resizeObserver = new ResizeObserver(handleResizeUpdate);
        resizeObserver.observe(container);

        const contentElement = container.firstElementChild;
        if (contentElement) {
            resizeObserver.observe(contentElement);
        }

        container.addEventListener('scroll', handleScrollUpdate, { passive: true });

        handleResizeUpdate();

        return () => {
            resizeObserver.unobserve(container);
            if (contentElement) {
                resizeObserver.unobserve(contentElement);
            }
            container.removeEventListener('scroll', handleScrollUpdate);
        };
    }, [isStreaming, scrollContainerToBottom, updateScrollState]);

    useLayoutEffect(() => {
        if (!isStreaming) {
            shouldStickToBottomRef.current = false;
        }
    }, [isStreaming]);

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
                scrollToBottom('auto', { stickToBottom: isStreaming });
            } else if (scrollState.isAtBottom) {
                scrollToBottom('smooth', { stickToBottom: isStreaming });
            }
        }

        prevMessagesLengthRef.current = messages.length;
    }, [isStreaming, messages, scrollState.isAtBottom, scrollToBottom]);

    return {
        containerRef,
        messagesEndRef,
        scrollToBottom,
        scrollByPage,
        isAtTop: scrollState.isAtTop,
        isAtBottom: scrollState.isAtBottom,
        isScrollable: scrollState.isScrollable,
    };
}
