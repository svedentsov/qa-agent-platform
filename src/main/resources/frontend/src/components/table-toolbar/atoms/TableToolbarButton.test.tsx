import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { TableToolbarButton } from './TableToolbarButton';

describe('TableToolbarButton', () => {
    afterEach(() => {
        cleanup();
        document.getElementById('tooltip-root')?.remove();
    });

    it('uses the tooltip as the accessible name for an icon-only button', () => {
        render(
            <TableToolbarButton
                icon={<svg aria-hidden="true" />}
                tooltip="Клонировать выбранные"
            />
        );

        expect(screen.getByRole('button', { name: 'Клонировать выбранные' })
            .getAttribute('data-table-toolbar-button')).toBe('true');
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

    it('shows its tooltip only on a fresh pointer hover and dismisses it on click', () => {
        const tooltipRoot = document.createElement('div');
        tooltipRoot.id = 'tooltip-root';
        document.body.appendChild(tooltipRoot);

        render(
            <TableToolbarButton
                icon={<svg aria-hidden="true" />}
                tooltip="Обновить"
            />
        );

        const button = screen.getByRole('button', { name: 'Обновить' });
        const trigger = button.parentElement!;
        const tooltip = screen.getByRole('tooltip', { hidden: true });

        fireEvent.focus(button);
        expect(tooltip.getAttribute('aria-hidden')).toBe('true');

        fireEvent.mouseEnter(trigger);
        expect(tooltip.getAttribute('aria-hidden')).toBe('false');

        fireEvent.click(button);
        expect(tooltip.getAttribute('aria-hidden')).toBe('true');

        fireEvent.mouseLeave(trigger);
        fireEvent.mouseEnter(trigger);
        expect(tooltip.getAttribute('aria-hidden')).toBe('false');
    });
});
