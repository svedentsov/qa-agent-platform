import { useState, useRef, useEffect, useCallback, DependencyList } from 'react';

/** Порог в пикселях от низа, при котором считаем, что пользователь находится внизу. */
const SCROLL_THRESHOLD = 100;

/**
 * Хук для управления поведением прокрутки в контейнере сообщений чата.
 * @param {DependencyList} dependencies - Массив зависимостей, при изменении которых нужно проверять скролл.
 * @returns {{
 *  containerRef: React.RefObject<HTMLDivElement>,
 *  messagesEndRef: React.RefObject<HTMLDivElement>,
 *  showScrollButton: boolean,
 *  scrollToBottom: (behavior?: ScrollBehavior) => void
 * }} - Состояние и функции для управления скроллом.
 */
export function useScrollManager(dependencies: DependencyList) {
    const containerRef = useRef<HTMLDivElement>(null);
    const messagesEndRef = useRef<HTMLDivElement>(null);
    const [isAtBottom, setIsAtBottom] = useState(true);
    const isScrollingRef = useRef(false);

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });
            setTimeout(() => { isScrollingRef.current = false; }, 300); // Предотвращаем срабатывание handleScroll во время анимации
        }
    }, []);

    useEffect(() => {
        const container = containerRef.current;
        if (!container) return;

        const handleScroll = () => {
            if (isScrollingRef.current) return;
            const { scrollHeight, scrollTop, clientHeight } = container;
            const atBottom = scrollHeight - scrollTop - clientHeight < SCROLL_THRESHOLD;
            setIsAtBottom(atBottom);
        };

        container.addEventListener('scroll', handleScroll, { passive: true });
        handleScroll();

        return () => container.removeEventListener('scroll', handleScroll);
    }, []);

    useEffect(() => {
        if (isAtBottom) {
            scrollToBottom('smooth');
        }
    }, dependencies);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, scrollToBottom };
}
