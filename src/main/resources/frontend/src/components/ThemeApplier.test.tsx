import { act, render } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { useThemeStore } from '../state/useThemeStore';
import { ThemeApplier } from './ThemeApplier';

describe('ThemeApplier CSP contract', () => {
  afterEach(() => {
    document.documentElement.removeAttribute('data-theme');
    document.documentElement.removeAttribute('data-color-mode');
    document.documentElement.removeAttribute('data-radius');
    document.documentElement.removeAttribute('style');
    act(() => {
      useThemeStore.getState().reset();
    });
  });

  it('applies theme selectors without creating an inline style attribute', () => {
    act(() => {
      useThemeStore.setState({
        theme: 'emerald',
        colorMode: 'dark',
        radius: 0.75,
      });
    });

    render(<ThemeApplier />);

    expect(document.documentElement.getAttribute('data-theme')).toBe('emerald');
    expect(document.documentElement.getAttribute('data-color-mode')).toBe('dark');
    expect(document.documentElement.getAttribute('data-radius')).toBe('0.75');
    expect(document.documentElement.hasAttribute('style')).toBe(false);
  });
});
