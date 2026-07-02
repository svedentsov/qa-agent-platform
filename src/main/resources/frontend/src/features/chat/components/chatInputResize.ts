import type { PointerEvent as ReactPointerEvent } from 'react';

export const INPUT_RESIZE_HANDLE_LABEL = 'Изменить высоту поля ввода';
export const INPUT_RESIZE_MIN_HEIGHT = 84;
export const INPUT_RESIZE_SCROLLABLE_MIN_HEIGHT = 90;
export const INPUT_RESIZE_DESKTOP_MAX_HEIGHT = 720;
export const INPUT_RESIZE_MOBILE_MAX_HEIGHT = 520;
export const INPUT_RESIZE_KEY_STEP = 24;
export const INPUT_RESIZE_HANDLE_HEIGHT = 12;
export const INPUT_RESIZE_MAX_TOGGLE_TOLERANCE = 2;
export const INPUT_RESIZE_REPEAT_HANDLE_TIMEOUT_MS = 2500;
export const INPUT_RESIZE_REPEAT_HANDLE_POINTER_TOLERANCE = 18;

export interface InputResizeState {
    pointerId: number;
    startY: number;
    startHeight: number;
}

export interface InputResizeRepeatHandle {
    top: number;
    left: number;
    width: number;
}

export const clampNumber = (value: number, min: number, max: number): number => {
    return Math.min(Math.max(value, min), max);
};

export const getInputResizeBounds = (minHeight = INPUT_RESIZE_MIN_HEIGHT) => {
    if (typeof window === 'undefined') {
        return {
            minHeight,
            maxHeight: INPUT_RESIZE_DESKTOP_MAX_HEIGHT,
        };
    }

    const isMobileViewport = window.innerWidth <= 720;
    const viewportMaxHeight = window.innerHeight * (isMobileViewport ? 0.68 : 0.78);
    const absoluteMaxHeight = isMobileViewport ? INPUT_RESIZE_MOBILE_MAX_HEIGHT : INPUT_RESIZE_DESKTOP_MAX_HEIGHT;

    return {
        minHeight,
        maxHeight: Math.max(minHeight, Math.min(viewportMaxHeight, absoluteMaxHeight)),
    };
};

export const getPointerClientY = (event: ReactPointerEvent<HTMLDivElement>): number => {
    return Number.isFinite(event.clientY) ? event.clientY : 0;
};
