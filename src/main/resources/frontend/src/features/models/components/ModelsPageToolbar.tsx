import React, { FC, useState, useEffect, useCallback, useRef } from 'react';
import { Plus } from 'lucide-react';
import toast from 'react-hot-toast';
import { useQueryClient } from '@tanstack/react-query';
import { useModelsStore } from '../useModelsStore';
import * as modelsApi from '../api/modelsApi';
import { PullModelPanel } from './PullModelPanel';
import { Button } from '../../../components';
import { PullProgress } from '../types';

const SPEED_SAMPLE_INTERVAL_MS = 1000;

const parseByteValue = (value?: string): number | null => {
    const parsed = Number(value);
    return Number.isFinite(parsed) && parsed >= 0 ? parsed : null;
};

const parseSpeedBytesPerSecond = (value?: string): number | null => {
    const match = value?.match(/^(\d+(?:\.\d+)?)\s*(B|KB|MB|GB|TB)\/s$/i);
    if (!match) {
        return null;
    }

    const unitPower: Record<string, number> = {
        B: 0,
        KB: 1,
        MB: 2,
        GB: 3,
        TB: 4
    };
    const speed = Number(match[1]);
    const power = unitPower[match[2].toUpperCase()];
    if (!Number.isFinite(speed) || power === undefined) {
        return null;
    }
    return Math.round(speed * Math.pow(1024, power));
};

const formatSpeed = (bytesPerSecond: number): string => {
    if (bytesPerSecond < 1024) {
        return `${bytesPerSecond} B/s`;
    }

    const units = ['KB/s', 'MB/s', 'GB/s', 'TB/s'];
    let value = bytesPerSecond;
    let unitIndex = -1;
    while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex++;
    }
    return `${value.toFixed(1)} ${units[unitIndex]}`;
};

const createPullProgress = (rawText: string, fallbackModelName: string, previous?: PullProgress | null): PullProgress => {
    const parts = rawText.split('|').map((part) => part.trim()).filter(Boolean);
    const percentMatch = parts[1]?.match(/(\d+(?:\.\d+)?)\s*%/);
    const percent = percentMatch ? Math.min(100, Math.max(0, Number(percentMatch[1]))) : null;
    const modelName = parts.length > 1 ? parts[0] : fallbackModelName;
    const serverSpeed = parts[2] || null;
    const serverSpeedBytesPerSecond = parseSpeedBytesPerSecond(serverSpeed || undefined);
    const downloadedBytes = parseByteValue(parts[3]);
    const totalBytes = parseByteValue(parts[4]);
    const now = Date.now();
    const isSameModel = previous?.modelName === modelName;
    let speedBytesPerSecond = isSameModel ? previous.speedBytesPerSecond ?? null : null;
    let speedSampleStartedAt = isSameModel ? previous.speedSampleStartedAt ?? previous.updatedAt : now;
    let speedSampleDownloadedBytes = isSameModel
        ? previous.speedSampleDownloadedBytes ?? previous.downloadedBytes ?? downloadedBytes
        : downloadedBytes;

    if (downloadedBytes !== null) {
        const previousDownloadedBytes = isSameModel ? previous.downloadedBytes : null;
        const shouldResetSample = !isSameModel
            || previousDownloadedBytes === null
            || previousDownloadedBytes === undefined
            || downloadedBytes < previousDownloadedBytes;

        if (shouldResetSample) {
            speedBytesPerSecond = serverSpeedBytesPerSecond;
            speedSampleStartedAt = now;
            speedSampleDownloadedBytes = downloadedBytes;
        } else {
            const elapsedMs = now - speedSampleStartedAt;
            if (elapsedMs >= SPEED_SAMPLE_INTERVAL_MS && speedSampleDownloadedBytes !== null) {
                const downloadedDelta = downloadedBytes - speedSampleDownloadedBytes;
                speedBytesPerSecond = downloadedDelta >= 0
                    ? Math.round((downloadedDelta * 1000) / elapsedMs)
                    : serverSpeedBytesPerSecond;
                speedSampleStartedAt = now;
                speedSampleDownloadedBytes = downloadedBytes;
            }
        }
    } else if (!isSameModel || now - speedSampleStartedAt >= SPEED_SAMPLE_INTERVAL_MS) {
        speedBytesPerSecond = serverSpeedBytesPerSecond;
        speedSampleStartedAt = now;
    }

    const speed = speedBytesPerSecond && speedBytesPerSecond > 0
        ? formatSpeed(speedBytesPerSecond)
        : isSameModel ? previous.speed : serverSpeed;
    return {
        modelName,
        statusText: percent === null ? rawText : `${percent}%`,
        percent,
        speed,
        speedBytesPerSecond,
        speedSampleStartedAt,
        speedSampleDownloadedBytes,
        downloadedBytes,
        totalBytes,
        rawText,
        updatedAt: now
    };
};

export const ModelsPageToolbar: FC = () => {
    const {
        isPulling, pullProgress, setPullState,
        activePullTaskId, setActivePullTaskId
    } = useModelsStore();

    const queryClient = useQueryClient();
    const [isPanelOpen, setIsPanelOpen] = useState(false);
    const subscribedTaskIdRef = useRef<string | null>(null);
    const pullProgressRef = useRef<PullProgress | null>(pullProgress);

    useEffect(() => {
        pullProgressRef.current = pullProgress;
    }, [pullProgress]);

    const finishPull = useCallback(() => {
        setPullState(false, null);
        setActivePullTaskId(null);
        subscribedTaskIdRef.current = null;
        pullProgressRef.current = null;
        queryClient.invalidateQueries({ queryKey: ['models'] });
    }, [queryClient, setPullState, setActivePullTaskId]);

    const subscribeToProgress = useCallback(async (taskId: string, modelName?: string) => {
        const fallbackModelName = modelName || pullProgress?.modelName || 'model';
        if (!pullProgress) {
            const initialProgress = createPullProgress('Initializing...', fallbackModelName, pullProgressRef.current);
            pullProgressRef.current = initialProgress;
            setPullState(true, initialProgress);
        }

        try {
            for await (const event of modelsApi.trackTaskStream(taskId)) {
                if (event.type === 'status_update') {
                    const nextProgress = createPullProgress(event.text, fallbackModelName, pullProgressRef.current);
                    pullProgressRef.current = nextProgress;
                    setPullState(true, nextProgress);
                } else if (event.type === 'done') {
                    toast.success(event.message);
                    finishPull();
                    return;
                } else if (event.type === 'error') {
                    if (event.message.includes('not found') || event.message.includes('не найдена')) {
                        finishPull();
                    } else {
                        toast.error(event.message);
                        finishPull();
                    }
                    return;
                }
            }
        } catch (error) {
            console.error('Поток событий потерял соединение:', error);
        }
    }, [finishPull, pullProgress, setPullState]);

    useEffect(() => {
        if (!activePullTaskId) {
            subscribedTaskIdRef.current = null;
            return;
        }
        if (subscribedTaskIdRef.current === activePullTaskId) {
            return;
        }

        subscribedTaskIdRef.current = activePullTaskId;
        subscribeToProgress(activePullTaskId, pullProgress?.modelName);
    }, [activePullTaskId, pullProgress?.modelName, subscribeToProgress]);

    const handlePullStarted = (taskId: string, modelName: string) => {
        setActivePullTaskId(taskId);
        const initialProgress = createPullProgress(`Starting ${modelName}...`, modelName, null);
        pullProgressRef.current = initialProgress;
        setPullState(true, initialProgress);
    };

    return (
        <>
            <Button
                variant="primary"
                icon={<Plus size={18} />}
                onClick={() => setIsPanelOpen(true)}
                disabled={isPulling}
            >
                Скачать модель
            </Button>

            <PullModelPanel
                isOpen={isPanelOpen}
                onClose={() => setIsPanelOpen(false)}
                onPullStarted={handlePullStarted}
            />
        </>
    );
};
