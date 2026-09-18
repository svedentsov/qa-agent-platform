import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TableFilterVisibilityControl } from './TableFilterVisibilityControl';
import { TableOptionFilterControl } from './TableOptionFilterControl';

const Harness = () => {
  const [visibility, setVisibility] = useState({
    status: true,
    score: true,
    evaluator: true,
  });
  const [activeCount, setActiveCount] = useState(2);
  return (
    <>
      <TableFilterVisibilityControl
        tooltip={activeCount > 0
          ? `Фильтры всех результатов: ${activeCount}`
          : 'Фильтры всех результатов'}
        activeCount={activeCount}
        onClearFilters={() => setActiveCount(0)}
        popoverLabel="Отображаемые фильтры"
        options={[
          { key: 'status', label: 'Статус', visible: visibility.status },
          { key: 'score', label: 'Оценка', visible: visibility.score },
          {
            key: 'evaluator',
            label: 'Проверка',
            visible: visibility.evaluator,
          },
        ]}
        onChange={(key, visible) => setVisibility(current => ({
          ...current,
          [key]: visible,
        }))}
      />
      <TableOptionFilterControl
        label="Статус"
        value={null}
        options={[{ value: 'COMPLETED', label: 'Рассчитано' }]}
        onChange={() => undefined}
        ariaLabel="Фильтр по статусу"
        popoverLabel="Выбор статуса"
        allOptionsLabel="Все статусы"
      />
    </>
  );
};

describe('TableFilterVisibilityControl', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('toggles available filters in a shared popover', () => {
    render(<Harness />);

    const control = screen.getByRole('group', {
      name: 'Фильтры всех результатов: 2',
    });
    const trigger = within(control).getByRole('button', {
      name: 'Фильтры всех результатов: 2',
    });
    expect(trigger.getAttribute('data-table-filter-trigger')).toBe('true');
    fireEvent.click(trigger);
    const dialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры',
    });
    expect(dialog.querySelector('svg')).toBeNull();
    const statusSwitch = within(dialog).getByRole('switch', {
      name: 'Статус',
    });
    expect(statusSwitch.getAttribute('aria-checked')).toBe('true');
    expect(statusSwitch.textContent).toContain('Вкл');

    fireEvent.click(statusSwitch);
    expect(within(dialog).getByRole('switch', {
      name: 'Статус',
    }).getAttribute('aria-checked')).toBe('false');
    expect(within(dialog).getByRole('switch', {
      name: 'Статус',
    }).textContent).toContain('Выкл');
  });

  it('closes another table filter and clears active filters from the badge', () => {
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));
    expect(screen.getByRole('dialog', { name: 'Выбор статуса' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтры всех результатов: 2',
    }));
    expect(screen.queryByRole('dialog', { name: 'Выбор статуса' })).toBeNull();
    expect(screen.getByRole('dialog', {
      name: 'Отображаемые фильтры',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтры',
    }));
    expect(screen.getByRole('button', {
      name: 'Фильтры всех результатов',
    })).toBeTruthy();
    expect(screen.queryByRole('dialog', {
      name: 'Отображаемые фильтры',
    })).toBeNull();
  });
});
