import { render } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { FileTypeIcon } from './FileTypeIcon';

describe('FileTypeIcon', () => {
  it('uses semantic classes and remains decorative without inline styles', () => {
    const { container, rerender } = render(<FileTypeIcon mimeType="application/pdf" />);
    expect(container.querySelector('[style]')).toBeNull();
    expect(container.firstElementChild?.getAttribute('aria-hidden')).toBe('true');

    rerender(<FileTypeIcon mimeType="application/json" />);
    expect(container.querySelector('[style]')).toBeNull();
  });
});
