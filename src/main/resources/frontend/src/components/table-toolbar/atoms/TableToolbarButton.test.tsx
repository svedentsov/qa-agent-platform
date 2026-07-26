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

    it('supports a text-only toolbar action', () => {
        const { container } = render(
            <TableToolbarButton
                iconOnly={false}
                tooltip="Настройка колонок"
            >
                Колонки 10/10
            </TableToolbarButton>
        );

        expect(screen.getByRole('button', { name: 'Колонки 10/10' })).toBeTruthy();
        expect(container.querySelector('svg')).toBeNull();
    });
});
