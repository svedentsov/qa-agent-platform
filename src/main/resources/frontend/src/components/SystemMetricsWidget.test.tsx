import React from 'react';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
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

    it('shows CPU temperature next to usage when it is available', async () => {
        window.localStorage.setItem('systemMetricsWidget_collapsed', 'false');
        vi.mocked(api.getSystemMetrics).mockResolvedValue({
            cpuUsage: 30.4,
            cpuTemperature: 61.2,
            memory: {
                usedMb: 1024,
                totalMb: 2048,
                usagePercent: 50,
            },
            gpu: null,
        });

        render(<SystemMetricsWidget />);

        await waitFor(() => {
            expect(screen.getByText('30.4% 61°C')).toBeTruthy();
        });
    });
});
