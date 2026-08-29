import React, { createRef } from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Checkbox } from './Checkbox';

afterEach(cleanup);

describe('Checkbox', () => {
  it('sets and clears the native indeterminate state through a forwarded ref', () => {
    const ref = createRef<HTMLInputElement>();
    const { rerender } = render(
      <Checkbox ref={ref} indeterminate>Выбрать часть строк</Checkbox>,
    );

    expect(ref.current?.indeterminate).toBe(true);
    expect(ref.current?.getAttribute('aria-checked')).toBe('mixed');

    rerender(<Checkbox ref={ref} indeterminate={false}>Выбрать часть строк</Checkbox>);
    expect(ref.current?.indeterminate).toBe(false);
    expect(ref.current?.hasAttribute('aria-checked')).toBe(false);
  });

  it('keeps label association and native checked behavior', () => {
    render(<Checkbox id="include-archived">Показывать архивные записи</Checkbox>);

    const input = screen.getByRole('checkbox', { name: 'Показывать архивные записи' }) as HTMLInputElement;
    expect(input.id).toBe('include-archived');
    expect(input.checked).toBe(false);

    fireEvent.click(screen.getByText('Показывать архивные записи'));
    expect(input.checked).toBe(true);
  });

  it('merges descriptions and error text into the accessible validation contract', () => {
    render(
      <>
        <span id="external-help">Внешняя подсказка</span>
        <Checkbox
          aria-describedby="external-help"
          description="Отметьте подтверждённые результаты."
          errorMessage="Нужно выбрать хотя бы один результат."
        >
          Подтверждено
        </Checkbox>
      </>,
    );

    const input = screen.getByRole('checkbox', { name: 'Подтверждено' });
    const description = screen.getByText('Отметьте подтверждённые результаты.');
    const error = screen.getByRole('alert');
    const describedBy = input.getAttribute('aria-describedby')?.split(' ') ?? [];

    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toEqual(expect.arrayContaining(['external-help', description.id, error.id]));
    expect(input.hasAttribute('style')).toBe(false);
  });

  it('honors disabled semantics without firing change handlers', () => {
    const onChange = vi.fn();
    render(<Checkbox disabled onChange={onChange}>Недоступный выбор</Checkbox>);

    const input = screen.getByRole('checkbox', { name: 'Недоступный выбор' }) as HTMLInputElement;
    input.click();

    expect(input.disabled).toBe(true);
    expect(input.checked).toBe(false);
    expect(onChange).not.toHaveBeenCalled();
  });
});
