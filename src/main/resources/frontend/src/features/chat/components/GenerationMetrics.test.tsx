import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { GenerationMetrics } from './GenerationMetrics';

describe('GenerationMetrics', () => {
    afterEach(() => {
        cleanup();
    });

    it('renders fast-route model and duration without empty token metrics', () => {
        render(
            <GenerationMetrics
                stats={{
                    model: 'fast-indexed-extractive',
                    totalTokens: null,
                    durationMs: 8,
                    tokensPerSecond: null,
                }}
            />
        );

        expect(screen.getByText('fast-indexed-extractive')).toBeTruthy();
        expect(screen.getByText('8 ms')).toBeTruthy();
        expect(screen.queryByText(/ток\/с/)).toBeNull();
        expect(screen.queryByText(/токен/)).toBeNull();
    });

    it('hides zero token and speed metrics from legacy stats payloads', () => {
        render(
            <GenerationMetrics
                stats={{
                    model: 'fast-indexed-extractive',
                    totalTokens: 0,
                    durationMs: 8,
                    tokensPerSecond: 0,
                }}
            />
        );

        expect(screen.getByText('fast-indexed-extractive')).toBeTruthy();
        expect(screen.getByText('8 ms')).toBeTruthy();
        expect(screen.queryByText('0 токенов')).toBeNull();
        expect(screen.queryByText('0,00 ток/с')).toBeNull();
    });

    it('renders token speed when token metrics are available', () => {
        render(
            <GenerationMetrics
                stats={{
                    model: 'llama3.2',
                    totalTokens: 128,
                    durationMs: 2000,
                    tokensPerSecond: 64,
                }}
            />
        );

        expect(screen.getByText('llama3.2')).toBeTruthy();
        expect(screen.getByText('2,00 s')).toBeTruthy();
        expect(screen.getByText('128 токенов')).toBeTruthy();
        expect(screen.getByText('64,00 ток/с')).toBeTruthy();
    });
});
