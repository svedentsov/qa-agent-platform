import { useCallback } from 'react';
import { flushSync } from 'react-dom';
import { useRouter } from '../../../hooks/useRouter';

type ViewTransition = {
    finished: Promise<void>;
    ready: Promise<void>;
    updateCallbackDone: Promise<void>;
    skipTransition: () => void;
};

type DocumentWithViewTransition = Document & {
    startViewTransition?: (callback: () => void | Promise<void>) => ViewTransition;
};

const supportsViewTransitions = () => {
    const transitionDocument = document as DocumentWithViewTransition;
    const prefersReducedMotion = typeof window.matchMedia === 'function'
        ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
        : false;

    return (
        typeof transitionDocument.startViewTransition === 'function' &&
        !prefersReducedMotion
    );
};

export function useKnowledgeRouteTransition() {
    const { navigate } = useRouter();

    const navigateWithTransition = useCallback((path: string | null) => {
        if (!supportsViewTransitions()) {
            navigate(path);
            return;
        }

        const transitionDocument = document as DocumentWithViewTransition;
        const transition = transitionDocument.startViewTransition?.(() => {
            flushSync(() => {
                navigate(path);
            });
        });

        void transition?.finished.catch(() => undefined);
    }, [navigate]);

    return {
        navigateWithTransition,
    };
}
