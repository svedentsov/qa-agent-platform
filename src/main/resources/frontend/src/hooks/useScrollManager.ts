import { useState, useRef, useLayoutEffect, useCallback, DependencyList } from 'react';

/** Порог в пикселях от низа, при котором считаем, что пользователь находится внизу. */
const SCROLL_THRESHOLD = 10;

/**
 * Хук для управления поведением прокрутки в контейнере сообщений чата.
 * @param {DependencyList} dependencies - Массив зависимостей. Первым элементом должен быть массив сообщений.
 * @returns {{
 *  containerRef: React.RefObject<HTMLDivElement>,
 *  messagesEndRef: React.RefObject<HTMLDivElement>,
 *  showScrollButton: boolean,
 *  showTopBorder: boolean,
 *  scrollToBottom: (behavior?: ScrollBehavior) => void
 * }}
 */
export function useScrollManager(dependencies: DependencyList) {
    const containerRef = useRef<HTMLDivElement>(null);
    const messagesEndRef = useRef<HTMLDivElement>(null);
    const [isAtBottom, setIsAtBottom] = useState(true);
    const [showTopBorder, setShowTopBorder] = useState(false);
    const isScrollingRef = useRef(false);

    const messages = (dependencies[0] as any[]) || [];

    const prevMessagesLengthRef = useRef(0);

    // Флаг для отслеживания первоначальной загрузки сообщений в сессии
    const isInitialLoadRef = useRef(true);

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        const container = containerRef.current;
        if (!container) return;

        // Если требуется мгновенная прокрутка (auto), устанавливаем scrollTop напрямую.
        if (behavior === 'auto') {
            container.scrollTop = container.scrollHeight;
            return;
        }

        // Для плавной прокрутки используем scrollIntoView
        if (messagesEndRef.current) {
            isScrollingRef.current = true;
            messagesEndRef.current.scrollIntoView({ behavior });

            const timeout = behavior === 'smooth' ? 350 : 50;
            setTimeout(() => { isScrollingRef.current = false; }, timeout);
        }
    }, []);

    // Отслеживание позиции скролла для отображения кнопок/границ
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

    // Логика автоматической прокрутки при изменении сообщений
    useLayoutEffect(() => {
        // Если сообщений нет (смена чата или очистка), сбрасываем состояние инициализации
        if (messages.length === 0) {
            isInitialLoadRef.current = true;
            prevMessagesLengthRef.current = 0;
            return;
        }

        const hasNewMessages = messages.length > prevMessagesLengthRef.current;

        if (hasNewMessages) {
            if (isInitialLoadRef.current) {
                // Первоначальная загрузка данных: мгновенно прыгаем вниз
                isInitialLoadRef.current = false;
                scrollToBottom('auto');
            } else if (isAtBottom) {
                // Новые сообщения в процессе активного чата: плавно скроллим
                scrollToBottom('smooth');
            }
        }

        prevMessagesLengthRef.current = messages.length;
    }, [messages, isAtBottom, scrollToBottom]);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, showTopBorder, scrollToBottom };
}
