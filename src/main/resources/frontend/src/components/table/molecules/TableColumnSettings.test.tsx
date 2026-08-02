import React, { useState } from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ColumnDef } from '../types';
import { TableColumnSettings } from './TableColumnSettings';

interface Row {
  id: string;
}

const defaultColumns: ColumnDef<Row>[] = [
  {
    key: 'checkbox',
    label: '',
    width: '32px',
    sortable: false,
    visible: true,
    order: 0,
  },
  {
    key: 'name',
    label: 'Название',
    width: '1fr',
    sortable: true,
    visible: true,
    order: 1,
    hideable: false,
  },
  {
    key: 'status',
    label: 'Статус',
    width: '120px',
    sortable: true,
    visible: true,
    order: 2,
  },
  {
    key: 'owner',
    label: 'Владелец',
    width: '160px',
    sortable: true,
    visible: false,
    order: 3,
  },
  {
    key: 'actions',
    label: '',
    width: '48px',
    sortable: false,
    visible: true,
    order: 4,
  },
];

interface HarnessProps {
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onReset?: () => void;
  onToggleVisibility?: (key: string) => void;
}

const Harness = ({
  onMoveColumn = vi.fn(),
  onReset = vi.fn(),
  onToggleVisibility = vi.fn(),
}: HarnessProps) => {
  const [columns, setColumns] = useState(() => defaultColumns.map(column => ({ ...column })));

  return (
    <TableColumnSettings
      columns={columns}
      onToggleVisibility={(key) => {
        onToggleVisibility(key);
        setColumns(current => current.map(column => (
          column.key === key ? { ...column, visible: !column.visible } : column
        )));
      }}
      onMoveColumn={onMoveColumn}
      onReset={() => {
        onReset();
        setColumns(defaultColumns.map(column => ({ ...column })));
      }}
      trigger={<button type="button">Колонки 2/3</button>}
    />
  );
};

const dispatchPrimaryPointerEvent = (
  target: Document | Element,
  type: 'pointerdown' | 'pointerup',
) => {
  const event = new Event(type, { bubbles: true, cancelable: true });
  Object.defineProperties(event, {
    button: { value: 0 },
    clientX: { value: 0 },
    clientY: { value: 0 },
    isPrimary: { value: true },
    pointerId: { value: 1 },
    pointerType: { value: 'mouse' },
  });
  fireEvent(target, event);
};

describe('TableColumnSettings', () => {
  afterEach(cleanup);

  it('opens a non-modal right drawer and manages column visibility immediately', async () => {
    const user = userEvent.setup();
    const onToggleVisibility = vi.fn();
    const trigger = render(<Harness onToggleVisibility={onToggleVisibility} />)
      .getByRole('button', { name: 'Колонки 2/3' });

    await user.click(trigger);

    const dialog = screen.getByRole('dialog', { name: 'Видимость колонок' });
    expect(dialog.getAttribute('aria-modal')).toBe('false');
    expect(document.activeElement).toBe(
      screen.getByRole('button', { name: 'Закрыть настройки колонок' }),
    );

    const lockedCheckbox = screen.getByRole('checkbox', { name: 'Название' }) as HTMLInputElement;
    const statusCheckbox = screen.getByRole('checkbox', { name: 'Статус' }) as HTMLInputElement;
    const ownerCheckbox = screen.getByRole('checkbox', { name: 'Владелец' }) as HTMLInputElement;

    expect(lockedCheckbox.checked).toBe(true);
    expect(lockedCheckbox.disabled).toBe(true);
    expect(statusCheckbox.checked).toBe(true);
    expect(ownerCheckbox.checked).toBe(false);
    expect(screen.getAllByRole('checkbox')).toHaveLength(3);

    await user.click(statusCheckbox);
    expect(onToggleVisibility).toHaveBeenCalledWith('status');
    expect(statusCheckbox.checked).toBe(false);

    await user.click(screen.getByRole('button', {
      name: 'Выбрать все колонки: отображается 1 из 3',
    }));

    expect(onToggleVisibility).toHaveBeenCalledWith('status');
    expect(onToggleVisibility).toHaveBeenCalledWith('owner');
    expect(screen.getByText('3/3')).toBeTruthy();
  });

  it('restores defaults without closing and returns focus to the trigger on Escape', async () => {
    const user = userEvent.setup();
    const onReset = vi.fn();
    render(<Harness onReset={onReset} />);
    const trigger = screen.getByRole('button', { name: 'Колонки 2/3' });

    await user.click(trigger);
    await user.click(screen.getByRole('checkbox', { name: 'Статус' }));
    await user.click(screen.getByRole('button', { name: 'Восстановить по умолчанию' }));

    expect(onReset).toHaveBeenCalledOnce();
    expect(screen.getByRole('dialog', { name: 'Видимость колонок' })).toBeTruthy();
    expect((screen.getByRole('checkbox', { name: 'Статус' }) as HTMLInputElement).checked).toBe(true);

    await user.keyboard('{Escape}');

    expect(screen.queryByRole('dialog', { name: 'Видимость колонок' })).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('closes when the user presses outside the drawer', async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(screen.getByRole('button', { name: 'Колонки 2/3' }));
    expect(screen.getByRole('dialog', { name: 'Видимость колонок' })).toBeTruthy();

    await user.click(document.body);

    expect(screen.queryByRole('dialog', { name: 'Видимость колонок' })).toBeNull();
  });

  it('starts pointer reordering only from the six-dot drag handle', async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(screen.getByRole('button', { name: 'Колонки 2/3' }));

    const statusCheckbox = screen.getByRole('checkbox', { name: 'Статус' });
    const statusLabel = statusCheckbox.closest('label');
    const statusItem = statusLabel?.parentElement;
    const dragHandle = statusItem?.querySelector('button');
    expect(statusLabel).toBeTruthy();
    expect(dragHandle).toBeTruthy();

    const addEventListenerSpy = vi.spyOn(document, 'addEventListener');
    try {
      dispatchPrimaryPointerEvent(statusLabel!, 'pointerdown');
      expect(addEventListenerSpy.mock.calls.some(([type]) => type === 'pointermove')).toBe(false);

      dispatchPrimaryPointerEvent(dragHandle!, 'pointerdown');
      expect(addEventListenerSpy.mock.calls.some(([type]) => type === 'pointermove')).toBe(true);
      dispatchPrimaryPointerEvent(document, 'pointerup');
    } finally {
      addEventListenerSpy.mockRestore();
    }
  });
});
