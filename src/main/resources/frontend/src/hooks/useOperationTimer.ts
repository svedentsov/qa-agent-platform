import { useState, useEffect } from 'react';

export function useOperationTimer(isRunning: boolean, startTime: number | null): number {
    const [elapsedTime, setElapsedTime] = useState(0);

    useEffect(() => {
        let timer: number | undefined;

        if (isRunning && startTime) {
            timer = window.setInterval(() => {
                const elapsed = (Date.now() - startTime) / 1000;
                setElapsedTime(elapsed);
            }, 100);
        } else {
            setElapsedTime(0);
        }

        return () => window.clearInterval(timer);
    }, [isRunning, startTime]);

    return elapsedTime;
}
