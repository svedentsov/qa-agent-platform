import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { Input } from './elements/Input';
import { Textarea } from './elements/Textarea';
import { Field, Fieldset, FormField } from './FormFields';

describe('Field', () => {
  it('connects a long Russian label, hint and error to the control', () => {
    const label = 'Название проверяемого агента с уточнением для очень длинной русской локализации';
    const hint = 'Укажите уникальное имя, которое используется в журнале выполнения.';
    const error = 'Имя уже занято. Выберите другое название.';
    const { container } = render(
      <Field label={label} hint={hint} error={error} required disabled>
        <Input aria-describedby="external-description" />
      </Field>,
    );

    const control = screen.getByRole('textbox', { name: label }) as HTMLInputElement;
    const hintElement = screen.getByText(hint);
    const errorElement = screen.getByRole('alert');
    const labelElement = container.querySelector('label') as HTMLLabelElement;
    const describedBy = control.getAttribute('aria-describedby')?.split(/\s+/) ?? [];

    expect(control.id).not.toBe('');
    expect(labelElement.htmlFor).toBe(control.id);
    expect(control.required).toBe(true);
    expect(control.disabled).toBe(true);
    expect(control.getAttribute('aria-invalid')).toBe('true');
    expect(control.getAttribute('aria-errormessage')).toBe(errorElement.id);
    expect(describedBy).toEqual(['external-description', hintElement.id, errorElement.id]);
    expect(container.querySelector('[style]')).toBeNull();
  });

  it('preserves an explicit id and control state through the FormField alias', () => {
    render(
      <FormField label="Подробное описание" hint="Можно использовать кириллицу, CJK и emoji 🚀">
        <Textarea
          id="agent-description"
          aria-describedby="persistent-description"
          aria-invalid="grammar"
          required
        />
      </FormField>,
    );

    const control = screen.getByRole('textbox', { name: 'Подробное описание' }) as HTMLTextAreaElement;
    const hintElement = screen.getByText('Можно использовать кириллицу, CJK и emoji 🚀');

    expect(control.id).toBe('agent-description');
    expect(control.required).toBe(true);
    expect(control.getAttribute('aria-invalid')).toBe('grammar');
    expect(control.getAttribute('aria-describedby')).toBe(`persistent-description ${hintElement.id}`);
  });

  it('keeps generated control ids unique across fields', () => {
    render(
      <>
        <Field label="Первое поле"><Input /></Field>
        <Field label="Второе поле"><Input /></Field>
      </>,
    );

    const first = screen.getByLabelText('Первое поле');
    const second = screen.getByLabelText('Второе поле');
    expect(first.id).not.toBe(second.id);
  });

  it('does not move focus to the control when its label is clicked', async () => {
    const user = userEvent.setup();
    render(
      <>
        <button type="button">Снаружи</button>
        <Field label="Название">
          <Input />
        </Field>
      </>,
    );

    const outside = screen.getByRole('button', { name: 'Снаружи' });
    const control = screen.getByRole('textbox', { name: 'Название' });
    outside.focus();

    await user.click(screen.getByText('Название'));

    expect(document.activeElement).toBe(outside);
    expect(document.activeElement).not.toBe(control);
  });

  it('connects grouped controls to a shared fieldset error', () => {
    render(
      <Fieldset
        legend="Платформы"
        required
        hint="Можно выбрать несколько вариантов."
        error="Выберите хотя бы одну платформу."
      >
        <label><input type="checkbox" value="ANDROID" /> Android</label>
        <label><input type="checkbox" value="IOS" /> iOS</label>
      </Fieldset>,
    );

    const group = screen.getByRole('group', { name: 'Платформы' });
    const error = screen.getByRole('alert');
    const requiredDescription = screen.getByText('Обязательный выбор.');
    const describedBy = group.getAttribute('aria-describedby')?.split(/\s+/) ?? [];

    expect(group.getAttribute('aria-invalid')).toBe('true');
    expect(group.getAttribute('aria-required')).toBeNull();
    expect(group.getAttribute('aria-errormessage')).toBe(error.id);
    expect(describedBy).toContain(requiredDescription.id);
    expect(describedBy).toContain(error.id);
  });
});
