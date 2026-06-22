import React from 'react';
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useScrollManager } from './useScrollManager';

let resizeCallbacks: ResizeObserverCallback[] = [];
let scrollHeight = 1000;
let clientHeight = 300;
let latestScrollManager: ReturnType<typeof useScrollManager> | null = null;

class MockResizeObserver {
    private callback: ResizeObserverCallback;

    constructor(callback: ResizeObserverCallback) {
        this.callback = callback;
        resizeCallbacks.push(callback);
    }

    observe = vi.fn();
    unobserve = vi.fn();
    disconnect = vi.fn();
}

const installScrollMetrics = (node: HTMLDivElement) => {
    Object.defineProperty(node, 'scrollHeight', {
        configurable: true,
        get: () => scrollHeight,
    });
    Object.defineProperty(node, 'clientHeight', {
        configurable: true,
        get: () => clientHeight,
    });
};

const triggerResize = () => {
    resizeCallbacks.forEach(callback => callback([], {} as ResizeObserver));
};

const ScrollHarness = ({ messages, isStreaming = false }: { messages: string[]; isStreaming?: boolean }) => {
    const scrollManager = useScrollManager([messages, isStreaming]);
    latestScrollManager = scrollManager;

    return (
        <div>
            <div
                data-testid="scroll-container"
                ref={node => {
                    scrollManager.containerRef.current = node;
                    if (node) installScrollMetrics(node);
                }}
            >
                <div data-testid="messages-end" ref={scrollManager.messagesEndRef} />
            </div>
        </div>
    );
};

describe('useScrollManager', () => {
    beforeEach(() => {
        resizeCallbacks = [];
        scrollHeight = 1000;
        clientHeight = 300;
        latestScrollManager = null;
        vi.useFakeTimers();
        globalThis.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;
        Element.prototype.scrollIntoView = vi.fn();
    });

    afterEach(() => {
        cleanup();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('tracks scroll position without exposing a return-to-bottom affordance', () => {
        render(<ScrollHarness messages={['message-1']} />);

        const container = screen.getByTestId('scroll-container') as HTMLDivElement;
        expect(container.scrollTop).toBe(scrollHeight);
        expect(latestScrollManager?.scrollToBottom).toEqual(expect.any(Function));

        act(() => {
            container.scrollTop = 100;
            fireEvent.scroll(container);
        });
        expect(screen.queryByRole('button')).toBeNull();

        act(() => {
            container.scrollTop = 695;
            fireEvent.scroll(container);
        });
        expect(screen.queryByRole('button')).toBeNull();
    });

    it('reacts to resize changes and keeps programmatic return to bottom available', () => {
        render(<ScrollHarness messages={['message-1']} />);

        const container = screen.getByTestId('scroll-container') as HTMLDivElement;

        act(() => {
            container.scrollTop = 100;
            clientHeight = 250;
            triggerResize();
        });
        expect(screen.queryByRole('button')).toBeNull();

        act(() => {
            latestScrollManager?.scrollToBottom('auto');
        });

        expect(container.scrollTop).toBe(scrollHeight);
        expect(screen.queryByRole('button')).toBeNull();
    });

    it('sticks to the bottom while streaming content grows after an explicit return to bottom', () => {
        render(<ScrollHarness messages={['message-1']} isStreaming />);

        const container = screen.getByTestId('scroll-container') as HTMLDivElement;

        act(() => {
            container.scrollTop = 100;
            fireEvent.scroll(container);
            latestScrollManager?.scrollToBottom('auto', { stickToBottom: true });
        });

        expect(container.scrollTop).toBe(scrollHeight);

        act(() => {
            scrollHeight = 1300;
            triggerResize();
        });

        expect(container.scrollTop).toBe(scrollHeight);
    });

    it('stops sticking when the user scrolls away during streaming', () => {
        render(<ScrollHarness messages={['message-1']} isStreaming />);

        const container = screen.getByTestId('scroll-container') as HTMLDivElement;

        act(() => {
            latestScrollManager?.scrollToBottom('auto', { stickToBottom: true });
            container.scrollTop = 120;
            fireEvent.scroll(container);
            scrollHeight = 1300;
            triggerResize();
        });

        expect(container.scrollTop).toBe(120);
    });
});
