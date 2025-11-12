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

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });
            // Сбрасываем флаг после завершения анимации, чтобы handleScroll мог снова работать
            setTimeout(() => { isScrollingRef.current = false; }, 350);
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
            // Разделитель показываем, если контент можно скроллить И мы не в самом низу
            setShowTopBorder(isScrollable && !isCurrentlyAtBottom);
        };

        // Используем ResizeObserver для отслеживания изменения размера контента
        const resizeObserver = new ResizeObserver(handleStateUpdate);
        resizeObserver.observe(container);
        container.addEventListener('scroll', handleStateUpdate, { passive: true });

        handleStateUpdate(); // Первоначальная проверка

        return () => {
            resizeObserver.unobserve(container);
            container.removeEventListener('scroll', handleStateUpdate);
        };
    }, []); // Зависимости не нужны, так как мы используем ResizeObserver

    useEffect(() => {
        if (isAtBottom) {
            scrollToBottom('smooth');
        }
    // eslint-disable-next-line react-hooks/exhaustive-deps
    }, dependencies);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, showTopBorder, scrollToBottom };
}
