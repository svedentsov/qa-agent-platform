import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { Badge, type BadgeVariant } from './Badge';

describe('Badge', () => {
  it.each<BadgeVariant>(['default', 'primary', 'success', 'warning', 'danger', 'info', 'neutral'])(
    'renders the %s status through the semantic data variant without inline styles',
    (variant) => {
      render(<Badge variant={variant}>Статус</Badge>);

      const badge = screen.getByText('Статус');
      expect(badge.getAttribute('data-ui-badge')).toBe('true');
      expect(badge.getAttribute('data-variant')).toBe(variant);
      expect(badge.getAttribute('style')).toBeNull();
    },
  );

  it('keeps the custom color API CSP-safe and selects a readable foreground', () => {
    render(<Badge color="hsl(142, 71%, 88%)">Готово</Badge>);

    const badge = screen.getByText('Готово');
    expect(badge.getAttribute('data-custom-color')).toBe('true');
    expect(badge.getAttribute('data-custom-foreground')).toBe('dark');
    expect(badge.className).toContain('qa-csp-ds-');
    expect(badge.getAttribute('style')).toBeNull();
  });

  it('preserves long content and forwards descriptive aria attributes', () => {
    const label = 'Очень длинное описание статуса, которое не должно пропадать из доступного имени';
    render(
      <Badge size="md" aria-label={label} title={label}>
        {label}
      </Badge>,
    );

    const badge = screen.getByLabelText(label);
    expect(badge.textContent).toBe(label);
    expect(badge.getAttribute('data-size')).toBe('md');
    expect(badge.getAttribute('title')).toBe(label);
  });
});
