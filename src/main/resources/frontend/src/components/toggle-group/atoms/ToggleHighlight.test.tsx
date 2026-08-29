import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { ToggleHighlight } from './ToggleHighlight';

describe('ToggleHighlight', () => {
  it('moves dynamic geometry into a CSP-generated class', () => {
    const { container } = render(
      <ToggleHighlight style={{ transform: 'translateX(80px)', width: '64px' }} />,
    );
    const highlight = container.firstElementChild as HTMLElement;

    expect(highlight.className).toContain('qa-csp-ds-');
    expect(highlight.getAttribute('style')).toBeNull();
    expect(highlight.getAttribute('aria-hidden')).toBe('true');
  });
});
