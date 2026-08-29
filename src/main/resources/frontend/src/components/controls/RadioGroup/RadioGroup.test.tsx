import React, { useState } from 'react';
import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { RadioGroup, type RadioOption } from './RadioGroup';

type ReviewMode = 'balanced' | 'strict' | 'manual';

const options: ReadonlyArray<RadioOption<ReviewMode>> = [
  {
    value: 'balanced',
    label: 'Сбалансированная проверка',
    description: 'Проверяет основные риски и сохраняет обычную скорость выполнения.',
  },
  {
    value: 'strict',
    label: 'Строгая проверка всех доступных доказательств',
    description: 'Подходит для критических изменений с повышенными требованиями к качеству.',
  },
  {
    value: 'manual',
    label: 'Ручное подтверждение',
    disabled: true,
  },
];

afterEach(cleanup);

describe('RadioGroup', () => {
  it('connects a long Russian label, hint, option descriptions and validation error', () => {
    render(
      <div dir="rtl">
        <span id="external-radio-help">Дополнительное правило команды.</span>
        <RadioGroup
          aria-describedby="external-radio-help"
          label="Стратегия проверки результата перед публикацией в общей рабочей области"
          name="review-mode"
          value="balanced"
          onValueChange={vi.fn()}
          options={options}
          hint="Выберите режим, соответствующий уровню риска и срокам проверки."
          error="Подтвердите стратегию проверки перед продолжением."
          required
        />
      </div>,
    );

    const group = screen.getByRole('radiogroup', {
      name: 'Стратегия проверки результата перед публикацией в общей рабочей области',
    });
    const radios = screen.getAllByRole('radio') as HTMLInputElement[];
    const error = screen.getByRole('alert');
    const describedBy = group.getAttribute('aria-describedby')?.split(' ') ?? [];

    expect(radios).toHaveLength(3);
    expect(radios.every((radio) => radio.name === 'review-mode')).toBe(true);
    expect(radios.every((radio) => radio.required)).toBe(true);
    expect(radios[0].checked).toBe(true);
    expect(group.getAttribute('aria-required')).toBe('true');
    expect(group.getAttribute('aria-invalid')).toBe('true');
    expect(group.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toEqual(expect.arrayContaining(['external-radio-help', error.id]));
    expect(radios[0].getAttribute('aria-describedby')).toContain('description');
    expect(group.hasAttribute('style')).toBe(false);
    expect(radios.every((radio) => !radio.hasAttribute('style'))).toBe(true);
  });

  it('keeps the value controlled while native grouping provides arrow navigation', async () => {
    const user = userEvent.setup();
    const onValueChange = vi.fn();

    const Harness = () => {
      const [value, setValue] = useState<ReviewMode>('balanced');
      return (
        <RadioGroup
          label="Режим проверки"
          value={value}
          onValueChange={(nextValue, event) => {
            onValueChange(nextValue, event.type);
            setValue(nextValue);
          }}
          options={options.slice(0, 2)}
        />
      );
    };

    render(<Harness />);
    const balanced = screen.getByRole('radio', { name: /Сбалансированная проверка/ }) as HTMLInputElement;
    const strict = screen.getByRole('radio', { name: /Строгая проверка/ }) as HTMLInputElement;

    // JSDOM does not provide CSS.escape, which user-event uses to walk a native radio group.
    Object.defineProperty(window, 'CSS', {
      configurable: true,
      value: { escape: (name: string) => name },
    });
    balanced.focus();
    await user.keyboard('{ArrowDown}');

    expect(strict.checked).toBe(true);
    expect(document.activeElement).toBe(strict);
    expect(onValueChange).toHaveBeenCalledWith('strict', 'change');
  });

  it('honors group-level and option-level disabled states', async () => {
    const user = userEvent.setup();
    const onValueChange = vi.fn();
    const { rerender } = render(
      <RadioGroup
        label="Режим"
        value="balanced"
        onValueChange={onValueChange}
        options={options}
      />,
    );

    const manual = screen.getByRole('radio', { name: 'Ручное подтверждение' }) as HTMLInputElement;
    await user.click(manual);
    expect(manual.disabled).toBe(true);
    expect(onValueChange).not.toHaveBeenCalled();

    rerender(
      <RadioGroup
        label="Режим"
        value="balanced"
        onValueChange={onValueChange}
        options={options}
        disabled
      />,
    );

    const group = screen.getByRole('radiogroup') as HTMLFieldSetElement;
    expect(group.disabled).toBe(true);
    expect(group.getAttribute('aria-disabled')).toBe('true');
  });
});
