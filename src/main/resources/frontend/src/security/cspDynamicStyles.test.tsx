import { render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  __resetCspDynamicStylesForTests,
  cspClassName,
} from './cspDynamicStyles';

let stylesheetHost: HTMLStyleElement;

describe('CSP dynamic styles', () => {
  beforeEach(() => {
    stylesheetHost = document.createElement('style');
    stylesheetHost.dataset.qaCspTestHost = 'true';
    document.head.append(stylesheetHost);
    __resetCspDynamicStylesForTests();
  });

  afterEach(() => {
    stylesheetHost.remove();
    __resetCspDynamicStylesForTests();
  });

  it('converts an intrinsic JSX style prop into a CSS class', () => {
    render(
      <div
        className="existing"
        data-testid="target"
        style={{ width: 12, opacity: 0.5, '--qa-proof': 'ready' }}
      />,
    );

    const target = screen.getByTestId('target');
    expect(target.hasAttribute('style')).toBe(false);
    expect(target.className).toMatch(/^existing qa-csp-ds-[a-z0-9-]+$/);
    expect(getComputedStyle(target).width).toBe('12px');
    expect(getComputedStyle(target).opacity).toBe('0.5');
    expect(getComputedStyle(target).getPropertyValue('--qa-proof')).toBe('ready');
  });

  it('uses CSSOM property assignment and keeps declaration text out of selectors', () => {
    const className = cspClassName({
      color: 'red; } body { background: url(https://attacker.invalid)',
    });
    const rule = Array.from(document.styleSheets)
      .flatMap((stylesheet) => Array.from(stylesheet.cssRules))
      .find((candidate) => candidate instanceof CSSStyleRule && candidate.selectorText === `.${className}`);

    expect(rule).toBeInstanceOf(CSSStyleRule);
    expect((rule as CSSStyleRule).style.getPropertyValue('background')).toBe('');
    expect((rule as CSSStyleRule).selectorText).toBe(`.${className}`);
  });
});
