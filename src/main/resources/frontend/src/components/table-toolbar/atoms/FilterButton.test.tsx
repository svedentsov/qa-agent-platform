import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { FilterButton } from './FilterButton';

describe('FilterButton', () => {
    afterEach(() => {
        cleanup();
    });

    it('shows a clear control on the active filter badge without triggering the main button', () => {
        const onClick = vi.fn();
        const onClearFilters = vi.fn();

        render(
            <FilterButton
                tooltip=""
                count={2}
                onClick={onClick}
                onClearFilters={onClearFilters}
            />
        );

        const clearButton = screen.getByRole('button', { name: 'Сбросить фильтры' });
        expect(clearButton.getAttribute('data-button-height')).toBe('auto');

        fireEvent.click(clearButton);

        expect(onClearFilters).toHaveBeenCalledTimes(1);
        expect(onClick).not.toHaveBeenCalled();
    });

    it('can align a wide dropdown from the left edge of the button', () => {
        render(
            <FilterButton
                tooltip="Фильтры"
                dropdownAlign="left"
                dropdown={<div>Расширенные фильтры</div>}
            />
        );

        fireEvent.click(screen.getByRole('button', { name: 'Фильтры' }));

        const dropdown = screen.getByText('Расширенные фильтры').parentElement;
        expect(dropdown?.className).toContain('dropdownWrapperLeft');
    });
});
