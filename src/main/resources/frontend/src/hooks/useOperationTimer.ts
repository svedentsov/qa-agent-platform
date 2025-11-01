import { useState, useEffect } from 'react';

/**
 * @description Хук для управления таймером асинхронной операции. Инкапсулирует
 * логику таймера, чтобы избежать ненужных перерисовок родительских компонентов.
 * Обновляется каждые 100мс для плавной анимации.
 *
 * @param {boolean} isRunning - Флаг, указывающий, активна ли операция.
 * @param {number | null} startTime - Временная метка начала выполнения задачи в миллисекундах.
 *
 * @returns {number} Прошедшее время в секундах с точностью до десятых, или 0.
 */
export function useOperationTimer(isRunning: boolean, startTime: number | null): number {
    const [elapsedTime, setElapsedTime] = useState(0);

    useEffect(() => {
        let timer: number | undefined;

        if (isRunning && startTime) {
            // Обновляем таймер каждые 100 миллисекунд для плавной анимации
            timer = window.setInterval(() => {
                const elapsed = (Date.now() - startTime) / 1000;
                setElapsedTime(elapsed);
            }, 100);
        } else {
            setElapsedTime(0);
        }

        // Очистка при размонтировании компонента или изменении зависимостей.
        return () => window.clearInterval(timer);
    }, [isRunning, startTime]);

    return elapsedTime;
}
