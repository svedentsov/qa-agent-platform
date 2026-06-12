import { useCallback } from 'react';
import { flushSync } from 'react-dom';
import { useRouter } from '../../../hooks/useRouter';

const FALLBACK_EXIT_CLASS = 'knowledge-route-transition-exit';
const FALLBACK_ENTER_CLASS = 'knowledge-route-transition-enter';
const FALLBACK_EXIT_MS = 120;
const FALLBACK_ENTER_MS = 180;

let exitTimer: number | null = null;
let enterTimer: number | null = null;

const getTransitionRoot = () => document.documentElement;

const clearFallbackTimers = () => {
    if (exitTimer !== null) {
        window.clearTimeout(exitTimer);
        exitTimer = null;
    }
    if (enterTimer !== null) {
        window.clearTimeout(enterTimer);
        enterTimer = null;
    }
};

const clearTransitionClasses = () => {
    const root = getTransitionRoot();
    root.classList.remove(FALLBACK_EXIT_CLASS, FALLBACK_ENTER_CLASS);
};

const prefersReducedMotion = () => (
    window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
);

export function useKnowledgeRouteTransition() {
    const { navigate, pathname, search } = useRouter();

    const navigateWithTransition = useCallback((path: string | null) => {
        const targetPath = path ?? '/chat';
        if (targetPath === `${pathname}${search}`) {
            return;
        }

        if (typeof window === 'undefined' || prefersReducedMotion()) {
            navigate(path);
            return;
        }

        clearFallbackTimers();
        clearTransitionClasses();

        const root = getTransitionRoot();
        root.classList.add(FALLBACK_EXIT_CLASS);

        exitTimer = window.setTimeout(() => {
            try {
                flushSync(() => navigate(path));
            } catch (error) {
                root.classList.remove(FALLBACK_EXIT_CLASS, FALLBACK_ENTER_CLASS);
                exitTimer = null;
                throw error;
            }

            root.classList.remove(FALLBACK_EXIT_CLASS);
            root.classList.add(FALLBACK_ENTER_CLASS);

            enterTimer = window.setTimeout(() => {
                root.classList.remove(FALLBACK_ENTER_CLASS);
                enterTimer = null;
            }, FALLBACK_ENTER_MS);
            exitTimer = null;
        }, FALLBACK_EXIT_MS);
    }, [navigate, pathname, search]);

    const navigateImmediately = useCallback((path: string | null) => {
        clearFallbackTimers();
        clearTransitionClasses();
        navigate(path);
    }, [navigate]);

    return {
        navigateWithTransition,
        navigateImmediately,
    };
}
