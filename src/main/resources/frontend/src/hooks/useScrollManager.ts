import { useState, useRef, useEffect, useCallback, DependencyList } from 'react';

/** Порог в пикселях от низа, при котором считаем, что пользователь находится внизу. */
const SCROLL_THRESHOLD = 10;

/**
 * Хук для управления поведением прокрутки в контейнере сообщений чата.
 * @param {DependencyList} dependencies - Массив зависимостей, при изменении которых нужно проверять скролл.
 * @returns {{
 *  containerRef: React.RefObject<HTMLDivElement>,
 *  messagesEndRef: React.RefObject<HTMLDivElement>,
 *  showScrollButton: boolean,
 *  showTopBorder: boolean,
 *  scrollToBottom: (behavior?: ScrollBehavior) => void
 * }} - Состояние и функции для управления скроллом.
 */
export function useScrollManager(dependencies: DependencyList) {
    const containerRef = useRef<HTMLDivElement>(null);
    const messagesEndRef = useRef<HTMLDivElement>(null);
    const [isAtBottom, setIsAtBottom] = useState(true);
    const [showTopBorder, setShowTopBorder] = useState(false);
    const isScrollingRef = useRef(false);

    // Ключевое изменение №1: Храним предыдущую длину массива сообщений.
    const messages = (dependencies[0] as any[]) || [];
    const prevMessagesLengthRef = useRef(messages.length);

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });

            const timeout = behavior === 'smooth' ? 350 : 50;
            setTimeout(() => { isScrollingRef.current = false; }, timeout);
        }
    }, []);

    useEffect(() => {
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

    useEffect(() => {
        if (isAtBottom && messages.length > prevMessagesLengthRef.current) {
            scrollToBottom('smooth');
        }
        prevMessagesLengthRef.current = messages.length;
    }, [messages, isAtBottom, scrollToBottom]);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, showTopBorder, scrollToBottom };
}
