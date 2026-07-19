import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableToolbarButton } from './TableToolbarButton';

describe('TableToolbarButton', () => {
    afterEach(() => {
        cleanup();
    });

    it('uses the tooltip as the accessible name for an icon-only button', () => {
        render(
            <TableToolbarButton
                icon={<svg aria-hidden="true" />}
                tooltip="Клонировать выбранные"
            />
        );

        expect(screen.getByRole('button', { name: 'Клонировать выбранные' })).toBeTruthy();
    });

    it('keeps an explicit accessible name instead of replacing it with the tooltip', () => {
        render(
            <TableToolbarButton
                icon={<svg aria-hidden="true" />}
                tooltip="Визуальная подсказка"
                aria-label="Точное имя действия"
            />
        );

        expect(screen.getByRole('button', { name: 'Точное имя действия' })).toBeTruthy();
    });
});
