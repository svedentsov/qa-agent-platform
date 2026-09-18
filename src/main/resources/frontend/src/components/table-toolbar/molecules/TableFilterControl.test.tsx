import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import React from 'react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TableFilterControl } from './TableFilterControl';

describe('TableFilterControl', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('keeps only one table filter menu open at a time', () => {
    render(
      <>
        <TableFilterControl
          label="Статус"
          ariaLabel="Фильтр по статусу"
          popoverLabel="Выбор статуса"
        >
          <div>Значения статуса</div>
        </TableFilterControl>
        <TableFilterControl
          label="Оценка"
          ariaLabel="Фильтр по оценке"
          popoverLabel="Выбор оценки"
        >
          <div>Значения оценки</div>
        </TableFilterControl>
      </>,
    );

    const statusTrigger = screen.getByRole('button', {
      name: 'Фильтр по статусу: все значения',
    });
    const scoreTrigger = screen.getByRole('button', {
      name: 'Фильтр по оценке: все значения',
    });

    expect(statusTrigger.closest('[data-table-filter-control="true"]')).toBeTruthy();
    expect(statusTrigger.getAttribute('data-table-filter-trigger')).toBe('true');

    fireEvent.click(statusTrigger);
    expect(screen.getByRole('dialog', { name: 'Выбор статуса' })).toBeTruthy();
    expect(statusTrigger.getAttribute('aria-expanded')).toBe('true');

    fireEvent.click(scoreTrigger);
    expect(screen.queryByRole('dialog', { name: 'Выбор статуса' })).toBeNull();
    expect(screen.getByRole('dialog', { name: 'Выбор оценки' })).toBeTruthy();
    expect(statusTrigger.getAttribute('aria-expanded')).toBe('false');
    expect(scoreTrigger.getAttribute('aria-expanded')).toBe('true');

    fireEvent.click(statusTrigger);
    expect(screen.getByRole('dialog', { name: 'Выбор статуса' })).toBeTruthy();
    expect(screen.queryByRole('dialog', { name: 'Выбор оценки' })).toBeNull();
  });
});
