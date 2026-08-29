import React, { createRef } from 'react';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Slider } from './Slider';

afterEach(cleanup);

describe('Slider', () => {
  it('publishes native range limits, step and localized value text accessibly', () => {
    const ref = createRef<HTMLInputElement>();
    render(
      <div dir="rtl">
        <span id="external-slider-help">Ограничение проекта имеет приоритет.</span>
        <Slider
          ref={ref}
          aria-describedby="external-slider-help"
          label="Минимальный уровень уверенности для автоматического подтверждения результата"
          value={68}
          valueText="68 процентов"
          min={0}
          max={100}
          step={2}
          onValueChange={vi.fn()}
          hint="Более высокое значение уменьшает число автоматических подтверждений."
          error="Значение должно соответствовать политике проекта."
          required
        />
      </div>,
    );

    const slider = screen.getByRole('slider', {
      name: 'Минимальный уровень уверенности для автоматического подтверждения результата',
    }) as HTMLInputElement;
    const error = screen.getByRole('alert');
    const describedBy = slider.getAttribute('aria-describedby')?.split(' ') ?? [];

    expect(slider).toBe(ref.current);
    expect(slider.type).toBe('range');
    expect(slider.valueAsNumber).toBe(68);
    expect(slider.min).toBe('0');
    expect(slider.max).toBe('100');
    expect(slider.step).toBe('2');
    expect(slider.getAttribute('aria-valuetext')).toBe('68 процентов');
    expect(slider.getAttribute('aria-required')).toBe('true');
    expect(slider.getAttribute('aria-invalid')).toBe('true');
    expect(slider.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toEqual(expect.arrayContaining(['external-slider-help', error.id]));
    expect(screen.getByText('68 процентов').tagName).toBe('OUTPUT');
    expect(slider.hasAttribute('style')).toBe(false);
  });

  it('emits a number and remains controlled until the parent supplies it', () => {
    const onValueChange = vi.fn();
    const { rerender } = render(
      <Slider
        label="Порог"
        value={50}
        min={0}
        max={100}
        step={1}
        onValueChange={onValueChange}
      />,
    );
    const slider = screen.getByRole('slider') as HTMLInputElement;

    fireEvent.change(slider, { target: { value: '72' } });
    expect(onValueChange).toHaveBeenCalledWith(72, expect.anything());

    rerender(
      <Slider
        label="Порог"
        value={72}
        min={0}
        max={100}
        step={1}
        onValueChange={onValueChange}
      />,
    );
    expect(slider.valueAsNumber).toBe(72);
    expect(slider.getAttribute('aria-valuetext')).toBe('72');
  });

  it('uses native disabled behavior and does not emit changes', () => {
    const onValueChange = vi.fn();
    render(
      <Slider
        label="Недоступный порог"
        value={25}
        min={0}
        max={100}
        onValueChange={onValueChange}
        disabled
      />,
    );

    const slider = screen.getByRole('slider') as HTMLInputElement;
    fireEvent.change(slider, { target: { value: '30' } });

    expect(slider.disabled).toBe(true);
    expect(onValueChange).not.toHaveBeenCalled();
  });
});
