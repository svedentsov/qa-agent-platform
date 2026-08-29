import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
    ScheduleDataTable,
    ScheduleDialog,
    type ScheduleDataTableColumn,
} from './ScheduleUi';

afterEach(() => {
    cleanup();
});

describe('ScheduleUi adapters', () => {
    it('keeps sorting, keyboard row activation, and custom row actions accessible', () => {
        const onRowClick = vi.fn();
        const items = [
            { id: 'b', name: 'Beta' },
            { id: 'a', name: 'Alpha' },
        ];
        const columns: ScheduleDataTableColumn<(typeof items)[number]>[] = [
            {
                columnId: 'name',
                label: 'Имя',
                compare: (left, right) => left.name.localeCompare(right.name),
                renderCell: (item) => item.name,
            },
            {
                columnId: 'actions',
                label: 'Действия',
                renderCell: (item) => (
                    <button type="button" aria-label={`Действия ${item.name}`}>
                        Открыть
                    </button>
                ),
            },
        ];

        render(
            <ScheduleDataTable
                items={items}
                columns={columns}
                getRowId={(item) => item.id}
                getRowLabel={(item) => `Запись ${item.name}`}
                ariaLabel="Тестовое расписание"
                onRowClick={onRowClick}
            />,
        );

        expect(screen.getByRole('button', { name: 'Действия Alpha' })).toBeTruthy();
        fireEvent.click(screen.getByRole('button', { name: 'Имя' }));

        const dataRowIds = screen.getAllByRole('row')
            .map((row) => row.getAttribute('data-row-id'))
            .filter(Boolean);
        expect(dataRowIds).toEqual(['a', 'b']);

        fireEvent.keyDown(screen.getByRole('cell', { name: 'Запись Alpha' }), { key: 'Enter' });
        expect(onRowClick).toHaveBeenCalledWith(items[1]);
    });

    it('traps focus in the canonical dialog and closes it with Escape', async () => {
        const onOpenChange = vi.fn();

        render(
            <ScheduleDialog open onOpenChange={onOpenChange} title="Редактирование расписания">
                <button type="button">Сохранить</button>
            </ScheduleDialog>,
        );

        const dialog = screen.getByRole('dialog', { name: 'Редактирование расписания' });
        await waitFor(() => expect(dialog.contains(document.activeElement)).toBe(true));

        fireEvent.keyDown(document, { key: 'Escape' });
        expect(onOpenChange).toHaveBeenCalledWith(false);
    });
});
