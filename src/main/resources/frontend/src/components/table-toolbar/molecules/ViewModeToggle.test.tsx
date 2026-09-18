import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ViewModeToggle } from './ViewModeToggle';

afterEach(cleanup);

describe('ViewModeToggle', () => {
    it('keeps the default height contract and forwards an explicit touch-target opt-out', () => {
        const { rerender } = render(<ViewModeToggle value="list" onChange={() => undefined} />);
        expect(screen.getByRole('button').hasAttribute('data-button-height')).toBe(false);
        rerender(<ViewModeToggle value="list" onChange={() => undefined} data-button-height="auto" />);
        expect(screen.getByRole('button').getAttribute('data-button-height')).toBe('auto');
    });
    it('shows one current-view icon and cycles between table and cards', () => {
        const onChange = vi.fn();
        const { rerender } = render(<ViewModeToggle value="list" onChange={onChange} />);

        const tableMode = screen.getByRole('button', {
            name: 'Текущий вид: таблица. Переключить на карточки',
        });
        const buttonClassName = tableMode.className;
        expect(tableMode.getAttribute('data-view-mode')).toBe('list');
        expect(tableMode.getAttribute('data-table-toolbar-button')).toBe('true');
        expect(tableMode.querySelector('.lucide-layout-list')).toBeTruthy();

        fireEvent.click(tableMode);
        expect(onChange).toHaveBeenCalledWith('grid');

        rerender(<ViewModeToggle value="grid" onChange={onChange} />);
        const cardMode = screen.getByRole('button', {
            name: 'Текущий вид: карточки. Переключить на таблицу',
        });
        expect(cardMode.getAttribute('data-view-mode')).toBe('grid');
        expect(cardMode.className).toBe(buttonClassName);
        expect(cardMode.querySelector('.lucide-layout-grid')).toBeTruthy();

        fireEvent.click(cardMode);
        expect(onChange).toHaveBeenLastCalledWith('list');
    });
});
