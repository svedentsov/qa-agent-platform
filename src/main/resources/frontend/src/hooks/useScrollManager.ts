import { useState, useRef, useEffect, useCallback, DependencyList } from 'react';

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

    // Храним предыдущую длину массива сообщений.
    const messages = (dependencies[0] as any[]) || [];
    const prevMessagesLengthRef = useRef(messages.length);
    // Флаг для отслеживания первоначальной загрузки сообщений в сессии
    const isInitialLoadRef = useRef(true);

    const scrollToBottom = useCallback((behavior: ScrollBehavior = 'smooth') => {
        // Если требуется мгновенная прокрутка (auto) и у нас есть доступ к контейнеру,
        // используем прямую установку scrollTop.
        if (behavior === 'auto' && containerRef.current) {
            // Используем requestAnimationFrame для гарантии того, что браузер успел пересчитать scrollHeight
            requestAnimationFrame(() => {
                if (containerRef.current) {
                    containerRef.current.scrollTop = containerRef.current.scrollHeight;
                }
            });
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
        // Сброс флага при очистке сообщений (смена чата)
        if (messages.length === 0) {
            isInitialLoadRef.current = true;
            prevMessagesLengthRef.current = 0;
            return;
        }

        const hasNewMessages = messages.length > prevMessagesLengthRef.current;

        if (hasNewMessages) {
            if (isInitialLoadRef.current) {
                // Первоначальная загрузка: мгновенно прыгаем вниз
                isInitialLoadRef.current = false;
                scrollToBottom('auto');
            } else if (isAtBottom) {
                // Новые сообщения в активном чате: плавно скроллим
                scrollToBottom('smooth');
            }
        }

        prevMessagesLengthRef.current = messages.length;
    }, [messages, isAtBottom, scrollToBottom]);

    return { containerRef, messagesEndRef, showScrollButton: !isAtBottom, showTopBorder, scrollToBottom };
}
