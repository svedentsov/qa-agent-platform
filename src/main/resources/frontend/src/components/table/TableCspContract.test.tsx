import React from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { TableCellDetailsTooltip } from './atoms/TableCellDetailsTooltip';
import { TokensCell } from './atoms/TokensCell';
import { ActionsMenu } from './molecules/ActionsMenu';
import { InlineEditableSelect } from './molecules/InlineEditableSelect';
import { MiniProgress } from './molecules/MiniProgress';

const createTooltipRoot = () => {
  const root = document.createElement('div');
  root.id = 'tooltip-root';
  document.body.appendChild(root);
  return root;
};

describe('Legacy table CSP contract', () => {
  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('positions action and inline-edit menus without style attributes', () => {
    const onClose = vi.fn();
    render(
      <>
        <ActionsMenu
          isOpen
          position={{ top: 80, left: 120 }}
          items={[{ label: 'Открыть', onClick: vi.fn() }]}
          onClose={onClose}
        />
        <InlineEditableSelect
          value="open"
          options={[
            { value: 'open', label: 'Открыто', indicatorColor: '#16a34a' },
            { value: 'closed', label: 'Закрыто' },
          ]}
          onChange={vi.fn()}
          renderValue={() => 'Статус: открыт'}
        />
      </>,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Статус: открыт' }));

    expect(screen.getByRole('menu').querySelector('[style]')).toBeNull();
    expect(screen.getByRole('listbox').querySelector('[style]')).toBeNull();
    expect(screen.getByRole('option', { name: 'Открыто' }).querySelector('[style]')).toBeNull();
  });

  it('renders progress geometry through CSP classes and exposes progress semantics', () => {
    const tooltipRoot = createTooltipRoot();
    const { container } = render(
      <MiniProgress
        value={42}
        showValue
        status="processing"
        noTransition
        tooltipContent={(
          <>
            <span>Строки: 20 из 80</span>
            <span>Проверки: 1 020 из 4 080</span>
          </>
        )}
      />,
    );

    const progress = screen.getByRole('progressbar', { name: 'Генерация...' });
    expect(progress.getAttribute('aria-valuenow')).toBe('42');
    expect(container.querySelector('[style]')).toBeNull();

    fireEvent.focus(progress);
    expect(tooltipRoot.querySelector('[role="tooltip"]')).toBeTruthy();
    expect(tooltipRoot.textContent).toContain('Строки: 20 из 80');
    expect(tooltipRoot.textContent).toContain('Проверки: 1 020 из 4 080');
    expect(tooltipRoot.querySelector('[style]')).toBeNull();
  });

  it('keeps token and details tooltips keyboard-accessible and CSP-safe', () => {
    const tooltipRoot = createTooltipRoot();
    const { container } = render(
      <>
        <TokensCell
          totalTokens={12_345}
          inputTokens={10_000}
          outputTokens={2_345}
          totalCostUsd={0.12}
          inputCost={0.08}
          outputCost={0.04}
        />
        <TableCellDetailsTooltip content="Полное значение">
          Сокращённое значение
        </TableCellDetailsTooltip>
      </>,
    );

    const tokenTrigger = container.querySelector<HTMLElement>('[aria-label$="токенов"]');
    expect(tokenTrigger).toBeTruthy();
    fireEvent.focus(tokenTrigger!);
    fireEvent.focus(screen.getByText('Сокращённое значение'));

    expect(tooltipRoot.querySelectorAll('[role="tooltip"]')).toHaveLength(2);
    expect(tooltipRoot.querySelector('[style]')).toBeNull();
    expect(screen.getByText('Сокращённое значение').getAttribute('aria-describedby')).toBeTruthy();
  });
});
