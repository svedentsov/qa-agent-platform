import { createRef } from 'react';
import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Input } from './Input';
import { Textarea } from './Textarea';

describe('Legacy form controls', () => {
  it('forwards Input state, accessibility metadata and ref without leaking migration props', () => {
    const ref = createRef<HTMLInputElement>();
    render(
      <Input
        ref={ref}
        aria-label="Идентификатор агента"
        aria-describedby="agent-id-hint"
        error
        required
        disabled
      />,
    );

    const input = screen.getByRole('textbox', { name: 'Идентификатор агента' }) as HTMLInputElement;
    expect(ref.current).toBe(input);
    expect(input.required).toBe(true);
    expect(input.disabled).toBe(true);
    expect(input.getAttribute('aria-describedby')).toBe('agent-id-hint');
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(input.hasAttribute('error')).toBe(false);
  });

  it('forwards Textarea state and preserves an explicit aria-invalid value', () => {
    const ref = createRef<HTMLTextAreaElement>();
    render(
      <Textarea
        ref={ref}
        aria-label="Сценарий проверки"
        aria-invalid="spelling"
        required
      />,
    );

    const textarea = screen.getByRole('textbox', { name: 'Сценарий проверки' }) as HTMLTextAreaElement;
    expect(ref.current).toBe(textarea);
    expect(textarea.required).toBe(true);
    expect(textarea.getAttribute('aria-invalid')).toBe('spelling');
    expect(textarea.hasAttribute('error')).toBe(false);
    expect(textarea.hasAttribute('autoResize')).toBe(false);
  });
});
