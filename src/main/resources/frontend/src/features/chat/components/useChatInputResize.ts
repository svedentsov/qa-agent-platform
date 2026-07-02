import { useCallback, useEffect, useRef, useState } from 'react';
import type {
    CSSProperties,
    ClipboardEvent as ReactClipboardEvent,
    KeyboardEvent as ReactKeyboardEvent,
    MouseEvent as ReactMouseEvent,
    PointerEvent as ReactPointerEvent,
    RefObject
} from 'react';
import styles from './ChatInput.module.css';
import {
    INPUT_RESIZE_HANDLE_HEIGHT,
    INPUT_RESIZE_KEY_STEP,
    INPUT_RESIZE_MAX_TOGGLE_TOLERANCE,
    INPUT_RESIZE_MIN_HEIGHT,
    INPUT_RESIZE_REPEAT_HANDLE_POINTER_TOLERANCE,
    INPUT_RESIZE_REPEAT_HANDLE_TIMEOUT_MS,
    INPUT_RESIZE_SCROLLABLE_MIN_HEIGHT,
    InputResizeRepeatHandle,
    InputResizeState,
    clampNumber,
    getInputResizeBounds,
    getPointerClientY
} from './chatInputResize';

interface UseChatInputResizeArgs {
    editorRef: RefObject<HTMLDivElement>;
    agentMentionCount: number;
    inputLength: number;
    knowledgeMentionCount: number;
    promptUsageCount: number;
    selectedFileCount: number;
    handleInput: () => void;
    handlePaste: (event: ReactClipboardEvent<HTMLDivElement>) => void;
    handleKeyDown: (event: ReactKeyboardEvent<HTMLDivElement>) => void;
}

export const useChatInputResize = ({
    editorRef,
    agentMentionCount,
    inputLength,
    knowledgeMentionCount,
    promptUsageCount,
    selectedFileCount,
    handleInput,
    handlePaste,
    handleKeyDown,
}: UseChatInputResizeArgs) => {
    const inputWrapperRef = useRef<HTMLDivElement>(null);
    const editableScrollAreaRef = useRef<HTMLDivElement>(null);
    const inputResizeStateRef = useRef<InputResizeState | null>(null);
    const inputResizeIsMaximizedRef = useRef(false);
    const inputResizeRepeatHandleTimeoutRef = useRef<number | null>(null);
    const [hasScrollableInput, setHasScrollableInput] = useState(false);
    const [manualInputHeight, setManualInputHeight] = useState<number | null>(null);
    const [isResizingInput, setIsResizingInput] = useState(false);
    const [inputResizeRepeatHandle, setInputResizeRepeatHandle] = useState<InputResizeRepeatHandle | null>(null);
    const inputResizeMinHeight = hasScrollableInput ? INPUT_RESIZE_SCROLLABLE_MIN_HEIGHT : INPUT_RESIZE_MIN_HEIGHT;
    const inputWrapperClassName = [
        styles.inputWrapper,
        styles.inputWrapperResizable,
        hasScrollableInput ? styles.inputWrapperScrollable : '',
        manualInputHeight !== null ? styles.inputWrapperResized : '',
        isResizingInput ? styles.inputWrapperResizing : '',
    ].filter(Boolean).join(' ');
    const editableScrollAreaClassName = [
        styles.editableScrollArea,
        manualInputHeight !== null ? styles.editableScrollAreaResized : '',
    ].filter(Boolean).join(' ');
    const editableAreaClassName = [
        styles.editableArea,
    ].filter(Boolean).join(' ');
    const inputWrapperStyle = manualInputHeight === null
        ? undefined
        : ({ '--composer-resized-height': `${manualInputHeight}px` } as CSSProperties);
    const inputResizeRepeatHandleStyle = inputResizeRepeatHandle === null
        ? undefined
        : ({
            top: `${inputResizeRepeatHandle.top}px`,
            left: `${inputResizeRepeatHandle.left}px`,
            width: `${inputResizeRepeatHandle.width}px`,
        } as CSSProperties);

    const syncScrollableInputState = useCallback(() => {
        const scrollArea = editableScrollAreaRef.current;
        const hasOverflow = scrollArea
            ? scrollArea.scrollHeight - scrollArea.clientHeight > 1
            : false;

        setHasScrollableInput(previous => previous === hasOverflow ? previous : hasOverflow);
    }, []);

    const syncResizableInputState = useCallback(() => {
        syncScrollableInputState();
    }, [syncScrollableInputState]);

    useEffect(() => {
        const scrollArea = editableScrollAreaRef.current;
        const editor = editorRef.current;

        if (!scrollArea) {
            syncScrollableInputState();
            return undefined;
        }

        const scheduleSync = () => {
            window.setTimeout(syncScrollableInputState, 0);
        };

        syncScrollableInputState();

        const mutationObserver = editor ? new MutationObserver(scheduleSync) : null;
        mutationObserver?.observe(editor, { childList: true, subtree: true, characterData: true });

        if (typeof ResizeObserver === 'undefined') {
            window.addEventListener('resize', scheduleSync);

            return () => {
                window.removeEventListener('resize', scheduleSync);
                mutationObserver?.disconnect();
            };
        }

        const resizeObserver = new ResizeObserver(scheduleSync);
        resizeObserver.observe(scrollArea);
        if (editor) {
            resizeObserver.observe(editor);
        }
        window.addEventListener('resize', scheduleSync);

        return () => {
            resizeObserver.disconnect();
            mutationObserver?.disconnect();
            window.removeEventListener('resize', scheduleSync);
        };
    }, [editorRef, syncScrollableInputState]);

    useEffect(() => {
        syncScrollableInputState();
    }, [manualInputHeight, syncScrollableInputState]);

    useEffect(() => {
        if (manualInputHeight !== null && manualInputHeight < inputResizeMinHeight) {
            setManualInputHeight(inputResizeMinHeight);
        }
    }, [inputResizeMinHeight, manualInputHeight]);

    useEffect(() => {
        syncResizableInputState();
    }, [
        agentMentionCount,
        inputLength,
        knowledgeMentionCount,
        promptUsageCount,
        selectedFileCount,
        syncResizableInputState,
    ]);

    const syncResizableInputStateSoon = useCallback(() => {
        syncResizableInputState();
        window.setTimeout(syncResizableInputState, 0);
    }, [syncResizableInputState]);

    const handleEditorInput = useCallback(() => {
        handleInput();
        syncResizableInputStateSoon();
    }, [handleInput, syncResizableInputStateSoon]);

    const handleEditorPaste = useCallback((event: ReactClipboardEvent<HTMLDivElement>) => {
        handlePaste(event);
        syncResizableInputStateSoon();
    }, [handlePaste, syncResizableInputStateSoon]);

    const handleEditorKeyDown = useCallback((event: ReactKeyboardEvent<HTMLDivElement>) => {
        handleKeyDown(event);
        syncResizableInputStateSoon();
    }, [handleKeyDown, syncResizableInputStateSoon]);

    const resizeInputToHeight = useCallback((height: number) => {
        const { minHeight, maxHeight } = getInputResizeBounds(inputResizeMinHeight);
        setManualInputHeight(Math.round(clampNumber(height, minHeight, maxHeight)));
    }, [inputResizeMinHeight]);

    const getCurrentInputHeight = useCallback(() => {
        const wrapper = inputWrapperRef.current;
        const fallbackHeight = manualInputHeight ?? inputResizeMinHeight;

        if (!wrapper) {
            return fallbackHeight;
        }

        return Math.ceil(wrapper.getBoundingClientRect().height || fallbackHeight);
    }, [inputResizeMinHeight, manualInputHeight]);

    const clearInputResizeRepeatHandleTimer = useCallback(() => {
        if (inputResizeRepeatHandleTimeoutRef.current !== null) {
            window.clearTimeout(inputResizeRepeatHandleTimeoutRef.current);
            inputResizeRepeatHandleTimeoutRef.current = null;
        }
    }, []);

    const clearInputResizeRepeatHandle = useCallback(() => {
        clearInputResizeRepeatHandleTimer();
        setInputResizeRepeatHandle(null);
    }, [clearInputResizeRepeatHandleTimer]);

    const showInputResizeRepeatHandle = useCallback((event: ReactMouseEvent<HTMLDivElement>) => {
        const wrapper = inputWrapperRef.current;

        if (!wrapper || !Number.isFinite(event.clientX) || !Number.isFinite(event.clientY)) {
            clearInputResizeRepeatHandle();
            return;
        }

        const rect = wrapper.getBoundingClientRect();
        const left = rect.left + 12;
        const width = Math.max(0, rect.width - 24);

        if (width <= 0) {
            clearInputResizeRepeatHandle();
            return;
        }

        clearInputResizeRepeatHandleTimer();
        setInputResizeRepeatHandle({
            top: event.clientY - INPUT_RESIZE_HANDLE_HEIGHT / 2,
            left,
            width,
        });
        inputResizeRepeatHandleTimeoutRef.current = window.setTimeout(
            clearInputResizeRepeatHandle,
            INPUT_RESIZE_REPEAT_HANDLE_TIMEOUT_MS
        );
    }, [clearInputResizeRepeatHandle, clearInputResizeRepeatHandleTimer]);

    const handleResizePointerDown = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        if (typeof event.button === 'number' && event.button !== 0) {
            return;
        }

        event.preventDefault();
        event.stopPropagation();

        if (event.detail > 1) {
            return;
        }

        const startHeight = getCurrentInputHeight();
        inputResizeStateRef.current = {
            pointerId: event.pointerId,
            startY: getPointerClientY(event),
            startHeight,
        };
        setIsResizingInput(true);
        resizeInputToHeight(startHeight);
        event.currentTarget.setPointerCapture?.(event.pointerId);
    }, [getCurrentInputHeight, resizeInputToHeight]);

    const updateInputResize = useCallback((pointerId: number, clientY: number) => {
        const resizeState = inputResizeStateRef.current;

        if (!resizeState || resizeState.pointerId !== pointerId) {
            return;
        }

        const nextHeight = resizeState.startHeight + resizeState.startY - clientY;
        inputResizeIsMaximizedRef.current = false;
        resizeInputToHeight(nextHeight);
    }, [resizeInputToHeight]);

    const stopInputResize = useCallback((pointerId?: number) => {
        const resizeState = inputResizeStateRef.current;

        if (resizeState && typeof pointerId === 'number' && resizeState.pointerId !== pointerId) {
            return;
        }

        inputResizeStateRef.current = null;
        setIsResizingInput(false);
    }, []);

    const handleResizePointerMove = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        event.preventDefault();
        updateInputResize(event.pointerId, getPointerClientY(event));
    }, [updateInputResize]);

    const finishInputResize = useCallback((event: ReactPointerEvent<HTMLDivElement>) => {
        event.currentTarget.releasePointerCapture?.(event.pointerId);
        stopInputResize(event.pointerId);
    }, [stopInputResize]);

    const handleResizeDoubleClick = useCallback((event: ReactMouseEvent<HTMLDivElement>) => {
        event.preventDefault();
        event.stopPropagation();
        stopInputResize();
        showInputResizeRepeatHandle(event);

        const { minHeight, maxHeight } = getInputResizeBounds(inputResizeMinHeight);
        const currentHeight = Math.round(clampNumber(getCurrentInputHeight(), minHeight, maxHeight));
        const isMaximized = inputResizeIsMaximizedRef.current
            || Math.abs(currentHeight - maxHeight) <= INPUT_RESIZE_MAX_TOGGLE_TOLERANCE;

        if (isMaximized) {
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(minHeight);
            return;
        }

        inputResizeIsMaximizedRef.current = true;
        resizeInputToHeight(maxHeight);
    }, [getCurrentInputHeight, inputResizeMinHeight, resizeInputToHeight, showInputResizeRepeatHandle, stopInputResize]);

    useEffect(() => () => {
        clearInputResizeRepeatHandleTimer();
    }, [clearInputResizeRepeatHandleTimer]);

    useEffect(() => {
        if (!inputResizeRepeatHandle) {
            return undefined;
        }

        const handlePointerMove = (event: PointerEvent) => {
            const centerY = inputResizeRepeatHandle.top + INPUT_RESIZE_HANDLE_HEIGHT / 2;
            const isInsideX = event.clientX >= inputResizeRepeatHandle.left
                && event.clientX <= inputResizeRepeatHandle.left + inputResizeRepeatHandle.width;
            const isNearY = Math.abs(event.clientY - centerY) <= INPUT_RESIZE_REPEAT_HANDLE_POINTER_TOLERANCE;

            if (!isInsideX || !isNearY) {
                clearInputResizeRepeatHandle();
            }
        };

        window.addEventListener('pointermove', handlePointerMove, { passive: true });
        window.addEventListener('resize', clearInputResizeRepeatHandle);

        return () => {
            window.removeEventListener('pointermove', handlePointerMove);
            window.removeEventListener('resize', clearInputResizeRepeatHandle);
        };
    }, [clearInputResizeRepeatHandle, inputResizeRepeatHandle]);

    useEffect(() => {
        if (!isResizingInput) {
            return undefined;
        }

        const handleWindowPointerMove = (event: PointerEvent) => {
            const resizeState = inputResizeStateRef.current;

            if (!resizeState || resizeState.pointerId !== event.pointerId) {
                return;
            }

            event.preventDefault();
            updateInputResize(event.pointerId, Number.isFinite(event.clientY) ? event.clientY : resizeState.startY);
        };
        const handleWindowPointerEnd = (event: PointerEvent) => {
            stopInputResize(event.pointerId);
        };
        const handleWindowMouseMove = (event: MouseEvent) => {
            const resizeState = inputResizeStateRef.current;

            if (!resizeState) {
                return;
            }

            event.preventDefault();
            updateInputResize(resizeState.pointerId, Number.isFinite(event.clientY) ? event.clientY : resizeState.startY);
        };
        const handleWindowMouseEnd = () => {
            stopInputResize();
        };

        window.addEventListener('pointermove', handleWindowPointerMove);
        window.addEventListener('pointerup', handleWindowPointerEnd);
        window.addEventListener('pointercancel', handleWindowPointerEnd);
        window.addEventListener('mousemove', handleWindowMouseMove);
        window.addEventListener('mouseup', handleWindowMouseEnd);

        return () => {
            window.removeEventListener('pointermove', handleWindowPointerMove);
            window.removeEventListener('pointerup', handleWindowPointerEnd);
            window.removeEventListener('pointercancel', handleWindowPointerEnd);
            window.removeEventListener('mousemove', handleWindowMouseMove);
            window.removeEventListener('mouseup', handleWindowMouseEnd);
        };
    }, [isResizingInput, stopInputResize, updateInputResize]);

    const handleResizeKeyDown = useCallback((event: ReactKeyboardEvent<HTMLDivElement>) => {
        if (event.key === 'ArrowUp') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(getCurrentInputHeight() + INPUT_RESIZE_KEY_STEP);
        } else if (event.key === 'ArrowDown') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(getCurrentInputHeight() - INPUT_RESIZE_KEY_STEP);
        } else if (event.key === 'Home') {
            event.preventDefault();
            inputResizeIsMaximizedRef.current = false;
            resizeInputToHeight(inputResizeMinHeight);
        } else if (event.key === 'End') {
            event.preventDefault();
            const { maxHeight } = getInputResizeBounds(inputResizeMinHeight);
            inputResizeIsMaximizedRef.current = true;
            resizeInputToHeight(maxHeight);
        }
    }, [getCurrentInputHeight, inputResizeMinHeight, resizeInputToHeight]);

    return {
        inputWrapperRef,
        editableScrollAreaRef,
        inputResizeRepeatHandle,
        inputWrapperClassName,
        editableScrollAreaClassName,
        editableAreaClassName,
        inputWrapperStyle,
        inputResizeRepeatHandleStyle,
        handleEditorInput,
        handleEditorPaste,
        handleEditorKeyDown,
        syncResizableInputStateSoon,
        handleResizePointerDown,
        handleResizePointerMove,
        finishInputResize,
        handleResizeDoubleClick,
        handleResizeKeyDown,
    };
};
