import React from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { BulkActionButton } from './BulkActionButton';

describe('BulkActionButton', () => {
    afterEach(() => {
        cleanup();
    });

    it('exposes the selection-aware tooltip as its accessible name', () => {
        render(
            <BulkActionButton
                icon={<svg aria-hidden="true" />}
                selectedCount={2}
                tooltipWithSelection="Клонировать {count} выбранных"
                tooltipWithoutSelection="Выберите элементы для клонирования"
            />
        );

        expect(screen.getByRole('button', { name: 'Клонировать 2 выбранных' })).toBeTruthy();
    });

    it('keeps an unselected action named while disabling it', () => {
        render(
            <BulkActionButton
                icon={<svg aria-hidden="true" />}
                selectedCount={0}
                tooltipWithSelection="Удалить {count} выбранных"
                tooltipWithoutSelection="Выберите элементы для удаления"
            />
        );

        expect(screen.getByRole('button', { name: 'Выберите элементы для удаления' }).hasAttribute('disabled')).toBe(true);
    });
});
