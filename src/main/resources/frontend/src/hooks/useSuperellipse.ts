import { useLayoutEffect, RefObject } from 'react';
import { useThemeStore } from '../state/useThemeStore';

/**
 * @function getSuperellipsePath
 * @description Генерирует SVG path data для суперэллипса на основе размеров элемента и радиуса.
 * @param {number} width - Ширина элемента.
 * @param {number} height - Высота элемента.
 * @param {number} radius - Радиус скругления.
 * @returns {string} Строка для атрибута 'd' SVG-пути.
 */
function getSuperellipsePath(width: number, height: number, radius: number): string {
    const smoothness = 2.5;
    const r = Math.min(width / 2, height / 2, radius);
    if (r <= 0) {
        return `M 0,0 L ${width},0 L ${width},${height} L 0,${height} Z`;
    }
    const c = r * (1 - Math.pow(0.5, 1/smoothness));

    return [
      `M ${r},0`,
      `C ${c},0 0,${c} 0,${r}`,
      `L 0,${height - r}`,
      `C 0,${height - c} ${c},${height} ${r},${height}`,
      `L ${width - r},${height}`,
      `C ${width - c},${height} ${width},${height - c} ${width},${height - r}`,
      `L ${width},${r}`,
      `C ${width},${c} ${width - c},0 ${width - r},0`,
      'Z'
    ].join(' ');
}

/**
 * @description React-хук для применения clip-path в виде суперэллипса к элементу.
 * Отслеживает изменения размеров элемента и глобальных настроек темы.
 * @param {RefObject<T>} ref - Ref-объект DOM-элемента.
 */
export function useSuperellipse<T extends HTMLElement>(ref: RefObject<T>) {
    const cornerShape = useThemeStore(state => state.cornerRadiusShape);

    useLayoutEffect(() => {
        const element = ref.current;
        if (!element) return;

        const root = document.documentElement;

        const updateClipPath = () => {
            if (cornerShape === 'superellipse') {
                const radiusRem = parseFloat(root.getAttribute('data-radius') || '0.5');
                const computedStyle = getComputedStyle(element);
                const fontSize = parseFloat(computedStyle.fontSize);
                const radiusPx = radiusRem * fontSize;
                const { width, height } = element.getBoundingClientRect();

                // Предотвращаем расчет для элементов нулевого размера, чтобы избежать ошибок
                if (width === 0 || height === 0) return;

                const path = getSuperellipsePath(width, height, radiusPx);
                element.style.clipPath = `path('${path}')`;
                element.style.webkitClipPath = `path('${path}')`;
            } else {
                element.style.clipPath = '';
                element.style.webkitClipPath = '';
            }
        };

        const resizeObserver = new ResizeObserver(updateClipPath);
        resizeObserver.observe(element);

        const mutationObserver = new MutationObserver((mutationsList) => {
            for(const mutation of mutationsList) {
                if (mutation.type === 'attributes' && mutation.attributeName === 'data-radius') {
                    updateClipPath();
                }
            }
        });
        mutationObserver.observe(root, { attributes: true });

        return () => {
            resizeObserver.unobserve(element);
            mutationObserver.disconnect();
        };
    }, [ref, cornerShape]);
}
