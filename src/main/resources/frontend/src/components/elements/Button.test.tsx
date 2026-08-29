import { createRef } from 'react';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Upload } from 'lucide-react';
import { Button } from './Button';

describe('Button', () => {
  it('maps migration appearances to the shared variants without leaking attributes', () => {
    render(<Button appearance="primary">Сохранить</Button>);

    const button = screen.getByRole('button', { name: 'Сохранить' });
    expect(button.className).toContain('buttonPrimary');
    expect(button.hasAttribute('appearance')).toBe(false);
    expect(button.getAttribute('data-button-height')).toBe('32');
  });

  it('allows an explicit auto-height contract for composite touch targets', () => {
    render(<Button data-button-height="auto">Обновить</Button>);

    expect(screen.getByRole('button', { name: 'Обновить' })
      .getAttribute('data-button-height')).toBe('auto');
  });

  it('supports the legacy after icon position through the shared component', () => {
    render(
      <Button
        appearance="subtle"
        icon={<span data-testid="button-icon" />}
        iconPosition="after"
      >
        Назад
      </Button>,
    );

    const button = screen.getByRole('button', { name: 'Назад' });
    expect(button.className).toContain('buttonGhost');
    expect(button.lastElementChild?.firstElementChild).toBe(
      screen.getByTestId('button-icon'),
    );
  });

  it('provides a visually secondary variant for destructive actions', () => {
    render(<Button variant="danger-ghost">Удалить</Button>);

    expect(screen.getByRole('button', { name: 'Удалить' }).className).toContain(
      'buttonDangerGhost',
    );
  });

  it('normalizes button icons through a decorative size wrapper', () => {
    render(<Button icon={<Upload />} size="small">Загрузить</Button>);

    const button = screen.getByRole('button', { name: 'Загрузить' });
    const icon = button.querySelector('svg');
    const iconGraphic = icon?.parentElement;

    expect(icon).not.toBeNull();
    expect(iconGraphic?.className).toContain('iconGraphic');
    expect(iconGraphic?.getAttribute('aria-hidden')).toBe('true');
  });

  it('keeps long labels accessible under the global fixed-height contract', () => {
    const label = 'Сохранить изменения конфигурации и перейти к следующему этапу проверки';
    render(<Button size="large">{label}</Button>);

    const button = screen.getByRole('button', { name: label });
    expect(button.textContent).toBe(label);
    expect(button.className).toContain('buttonLarge');
    expect(button.getAttribute('data-button-height')).toBe('32');
  });

  it('retains its accessible name and disables interaction while loading', () => {
    const onClick = vi.fn();
    render(<Button loading onClick={onClick}>Сохранить</Button>);

    const button = screen.getByRole('button', { name: 'Сохранить' }) as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    expect(button.getAttribute('aria-busy')).toBe('true');
    expect(button.querySelector('[aria-hidden="true"]')).not.toBeNull();

    fireEvent.click(button);
    expect(onClick).not.toHaveBeenCalled();
  });

  it('supports an explicitly labelled icon-only touch target', () => {
    render(
      <Button iconOnly icon={<span data-testid="settings-icon" />} aria-label="Открыть настройки" />,
    );

    const button = screen.getByRole('button', { name: 'Открыть настройки' });
    expect(button.className).toContain('buttonIcon');
    expect(button.getAttribute('data-button-width')).toBe('auto');
    expect(screen.getByTestId('settings-icon')).toBeTruthy();
  });

  it('forwards a native button ref for focus management', () => {
    const ref = createRef<HTMLButtonElement>();

    render(<Button ref={ref}>Закрыть</Button>);

    expect(ref.current).toBe(screen.getByRole('button', { name: 'Закрыть' }));
  });

  it('removes a disabled anchor action from the tab order and blocks its click', () => {
    const onClick = vi.fn();
    render(
      <Button as="a" href="/projects" disabled onClick={onClick}>
        Проекты
      </Button>,
    );

    const link = screen.getByRole('link', { name: 'Проекты' });
    expect(link.getAttribute('aria-disabled')).toBe('true');
    expect(link.getAttribute('tabindex')).toBe('-1');

    const eventResult = fireEvent.click(link);
    expect(eventResult).toBe(false);
    expect(onClick).not.toHaveBeenCalled();
  });
});
