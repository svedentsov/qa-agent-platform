import React from 'react';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { SystemMetricsWidget } from './SystemMetricsWidget';

vi.mock('../api', () => ({
    api: {
        getSystemMetrics: vi.fn(),
    },
}));

describe('SystemMetricsWidget', () => {
    beforeEach(() => {
        window.localStorage.setItem('systemMetricsWidget_collapsed', 'true');
    });

    afterEach(() => {
        cleanup();
        window.localStorage.clear();
        vi.clearAllMocks();
    });

    it('keeps the compact collapse button out of the global button height rule', () => {
        render(<SystemMetricsWidget />);

        const collapseButton = screen.getByTitle('Развернуть');

        expect(collapseButton.getAttribute('data-button-height')).toBe('auto');
    });

    it('starts collapsed when no saved preference exists', () => {
        window.localStorage.removeItem('systemMetricsWidget_collapsed');

        render(<SystemMetricsWidget />);

        expect(screen.getByRole('button').getAttribute('aria-expanded')).toBe('false');
        expect(api.getSystemMetrics).not.toHaveBeenCalled();
    });

    it('keeps the panel open after a long pointer press on the header action', () => {
        vi.useFakeTimers();
        vi.mocked(api.getSystemMetrics).mockResolvedValue({
            cpuUsage: 12.5,
            memory: {
                usedMb: 512,
                totalMb: 2048,
                usagePercent: 25,
            },
            gpu: null,
        });

        try {
            render(<SystemMetricsWidget headerAction />);

            const collapseButton = screen.getByTitle('Развернуть');

            expect(collapseButton.getAttribute('data-app-header-utility')).toBe('system-metrics');

            fireEvent.pointerDown(collapseButton, { pointerType: 'mouse', button: 0 });

            expect(collapseButton.getAttribute('aria-expanded')).toBe('true');

            vi.advanceTimersByTime(1500);
            fireEvent.pointerUp(collapseButton, { pointerType: 'mouse', button: 0 });
            fireEvent.click(collapseButton);

            expect(collapseButton.getAttribute('aria-expanded')).toBe('true');
        } finally {
            vi.useRealTimers();
        }
    });

    it('shows CPU usage without processor temperature', async () => {
        window.localStorage.setItem('systemMetricsWidget_collapsed', 'false');
        vi.mocked(api.getSystemMetrics).mockResolvedValue({
            cpuUsage: 30.4,
            memory: {
                usedMb: 1024,
                totalMb: 2048,
                usagePercent: 50,
            },
            gpu: null,
        });

        render(<SystemMetricsWidget />);

        await waitFor(() => {
            expect(screen.getByText('30.4%')).toBeTruthy();
        });
    });

    it('shows GPU utilization, temperature, memory, and model', async () => {
        window.localStorage.setItem('systemMetricsWidget_collapsed', 'false');
        vi.mocked(api.getSystemMetrics).mockResolvedValue({
            cpuUsage: 30.4,
            memory: {
                usedMb: 1024,
                totalMb: 2048,
                usagePercent: 50,
            },
            gpu: {
                name: 'NVIDIA GeForce RTX 5080',
                usagePercent: 7,
                usedMb: 2048,
                totalMb: 16384,
                temperature: 42,
            },
        });

        render(<SystemMetricsWidget />);

        await waitFor(() => {
            expect(screen.getByText('GPU')).toBeTruthy();
            expect(screen.getByText('7% 42°C')).toBeTruthy();
            expect(screen.getByText('2.0/16.0 GB')).toBeTruthy();
            expect(screen.getByText('NVIDIA GeForce RTX 5080')).toBeTruthy();
        });
    });
});
