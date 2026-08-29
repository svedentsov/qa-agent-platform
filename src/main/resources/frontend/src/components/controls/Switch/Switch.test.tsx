import React, { createRef } from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Switch } from './Switch';

afterEach(cleanup);

describe('Switch', () => {
  it('exposes the controlled switch state and its complete field contract', () => {
    const ref = createRef<HTMLInputElement>();
    render(
      <div dir="rtl">
        <span id="external-switch-help">Политика действует для всех проектов.</span>
        <Switch
          ref={ref}
          aria-describedby="external-switch-help"
          label="Автоматически запускать углублённую проверку после каждого изменения конфигурации"
          checked
          onCheckedChange={vi.fn()}
          hint="Настройку можно изменить позднее без потери уже собранных результатов."
          error="Подтвердите право на изменение общей политики."
          required
        />
      </div>,
    );

    const control = screen.getByRole('switch', {
      name: 'Автоматически запускать углублённую проверку после каждого изменения конфигурации',
    }) as HTMLInputElement;
    const error = screen.getByRole('alert');
    const describedBy = control.getAttribute('aria-describedby')?.split(' ') ?? [];

    expect(control).toBe(ref.current);
    expect(control.type).toBe('checkbox');
    expect(control.checked).toBe(true);
    expect(control.getAttribute('aria-checked')).toBe('true');
    expect(control.required).toBe(true);
    expect(control.getAttribute('aria-required')).toBe('true');
    expect(control.getAttribute('aria-invalid')).toBe('true');
    expect(control.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toEqual(expect.arrayContaining(['external-switch-help', error.id]));
    expect(control.hasAttribute('style')).toBe(false);
  });

  it('reports a proposed value without becoming uncontrolled', () => {
    const onCheckedChange = vi.fn();
    const { rerender } = render(
      <Switch label="Публиковать автоматически" checked={false} onCheckedChange={onCheckedChange} />,
    );
    const control = screen.getByRole('switch') as HTMLInputElement;

    fireEvent.click(control);
    expect(onCheckedChange).toHaveBeenCalledWith(true, expect.anything());

    rerender(
      <Switch label="Публиковать автоматически" checked onCheckedChange={onCheckedChange} />,
    );
    expect(control.checked).toBe(true);
    expect(control.getAttribute('aria-checked')).toBe('true');
  });

  it('uses native disabled behavior and suppresses changes', () => {
    const onCheckedChange = vi.fn();
    render(
      <Switch
        label="Недоступная политика"
        checked={false}
        onCheckedChange={onCheckedChange}
        disabled
      />,
    );

    const control = screen.getByRole('switch') as HTMLInputElement;
    control.click();

    expect(control.disabled).toBe(true);
    expect(control.checked).toBe(false);
    expect(onCheckedChange).not.toHaveBeenCalled();
  });
});
