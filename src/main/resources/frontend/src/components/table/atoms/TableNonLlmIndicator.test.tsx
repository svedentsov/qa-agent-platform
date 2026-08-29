import { render, screen } from '@testing-library/react';
import React from 'react';
import { describe, expect, it } from 'vitest';
import { TableNonLlmIndicator } from './TableNonLlmIndicator';

describe('TableNonLlmIndicator', () => {
  it('announces the non-LLM execution mechanism without exposing the icon', () => {
    const { container } = render(<TableNonLlmIndicator />);

    const indicator = screen.getByRole('img', {
      name: 'Проверка выполнена без LLM',
    });
    expect(indicator.getAttribute('title')).toBe(
      'Проверка выполнена без LLM',
    );
    expect(indicator.getAttribute('data-table-non-llm-indicator')).toBe('true');
    expect(container.querySelector('svg')?.getAttribute('aria-hidden')).toBe(
      'true',
    );
  });
});
