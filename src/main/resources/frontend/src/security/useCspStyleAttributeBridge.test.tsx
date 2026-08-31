import React, { useLayoutEffect, useRef, useState } from 'react';
import { act, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { __resetCspDynamicStylesForTests } from './cspDynamicStyles';
import { useCspStyleAttributeBridge } from './useCspStyleAttributeBridge';

const VendorNode: React.FC<{ mode: 'compact' | 'expanded' | 'cleared' }> = ({ mode }) => {
  const ref = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    const node = ref.current;
    if (!node) return;
    if (mode === 'compact') node.setAttribute('style', 'width: 120px; opacity: 0.5;');
    else if (mode === 'expanded') {
      node.style.width = '240px';
      node.style.transition = 'transform 160ms ease';
      node.style.transform = 'translate(24px, 8px)';
      node.style.visibility = 'visible';
    }
    else node.removeAttribute('style');
  }, [mode]);

  if (mode === 'cleared') return null;
  return <div ref={ref} data-testid="vendor-node" />;
};

const Fixture: React.FC = () => {
  const [mode, setMode] = useState<'compact' | 'expanded' | 'cleared'>('compact');
  useCspStyleAttributeBridge('[data-csp-vendor-boundary]', '#vendor-measurement-node');

  return (
    <div data-csp-vendor-boundary>
      <button type="button" onClick={() => setMode('expanded')}>Expand</button>
      <button type="button" onClick={() => setMode('cleared')}>Clear</button>
      <VendorNode mode={mode} />
    </div>
  );
};

const generatedRuleFor = (className: string): CSSStyleRule | undefined => {
  for (const stylesheet of Array.from(document.styleSheets)) {
    try {
      const rule = Array.from(stylesheet.cssRules).find((candidate) => (
        candidate instanceof CSSStyleRule && candidate.selectorText === `.${className}`
      ));
      if (rule instanceof CSSStyleRule) return rule;
    } catch {
      // Ignore cross-origin stylesheets in the test document.
    }
  }
  return undefined;
};

describe('useCspStyleAttributeBridge', () => {
  beforeEach(() => __resetCspDynamicStylesForTests());

  afterEach(() => {
    document.getElementById('vendor-measurement-node')?.remove();
  });

  it('moves initial and updated vendor styles into CSP-safe generated classes', async () => {
    render(<Fixture />);
    const vendorNode = screen.getByTestId('vendor-node');

    await waitFor(() => expect(vendorNode.hasAttribute('style')).toBe(false));
    await waitFor(() => expect(vendorNode.className).toContain('qa-csp-ms-'));
    const initialClassName = vendorNode.className;
    expect(initialClassName).toContain('qa-csp-ms-');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('opacity')).toBe('0.5');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('width')).toBe('120px');

    act(() => screen.getByRole('button', { name: 'Expand' }).click());
    await waitFor(() => expect(vendorNode.hasAttribute('style')).toBe(false));
    await act(async () => {
      await new Promise(resolve => window.setTimeout(resolve, 0));
    });
    expect(vendorNode.className).toBe(initialClassName);
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('opacity')).toBe('0.5');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('width')).toBe('240px');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('transition'))
      .toBe('transform 160ms ease');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('transform'))
      .toBe('translate(24px, 8px)');
    expect(generatedRuleFor(initialClassName)?.style.getPropertyValue('visibility')).toBe('visible');

    act(() => screen.getByRole('button', { name: 'Clear' }).click());
    await waitFor(() => expect(screen.queryByTestId('vendor-node')).toBeNull());
    await waitFor(() => expect(vendorNode.className).not.toContain('qa-csp-ms-'));
    expect(generatedRuleFor(initialClassName)).toBeUndefined();
  });

  it('sanitizes an explicitly scoped measurement node outside the boundary', async () => {
    render(<Fixture />);
    const measurement = document.createElement('span');
    measurement.id = 'vendor-measurement-node';
    measurement.style.position = 'absolute';
    document.body.appendChild(measurement);

    await waitFor(() => expect(measurement.hasAttribute('style')).toBe(false));
    expect(measurement.className).toContain('qa-csp-ms-');
  });
});
