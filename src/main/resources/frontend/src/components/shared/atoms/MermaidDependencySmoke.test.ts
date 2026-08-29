import { afterAll, beforeAll, describe, expect, it } from 'vitest';

const cssStyleSheetDescriptor = Object.getOwnPropertyDescriptor(
  globalThis,
  'CSSStyleSheet',
);
const getBBoxDescriptor = Object.getOwnPropertyDescriptor(
  SVGElement.prototype,
  'getBBox',
);
const getComputedTextLengthDescriptor = Object.getOwnPropertyDescriptor(
  SVGElement.prototype,
  'getComputedTextLength',
);

class SmokeCssStyleSheet {
  readonly cssRules: Array<{ cssText: string }> = [];

  insertRule(rule: string, index = this.cssRules.length): number {
    this.cssRules.splice(index, 0, { cssText: rule });
    return index;
  }

  replaceSync(css: string): void {
    this.cssRules.splice(0, this.cssRules.length, { cssText: css });
  }
}

const restore = (
  target: object,
  property: PropertyKey,
  descriptor: PropertyDescriptor | undefined,
) => {
  if (descriptor) {
    Object.defineProperty(target, property, descriptor);
  } else {
    Reflect.deleteProperty(target, property);
  }
};

describe('Mermaid production dependency smoke', () => {
  beforeAll(() => {
    Object.defineProperty(globalThis, 'CSSStyleSheet', {
      configurable: true,
      value: SmokeCssStyleSheet,
    });
    Object.defineProperty(SVGElement.prototype, 'getBBox', {
      configurable: true,
      value: () => ({ x: 0, y: 0, width: 120, height: 24 }),
    });
    Object.defineProperty(SVGElement.prototype, 'getComputedTextLength', {
      configurable: true,
      value: () => 120,
    });
  });

  afterAll(() => {
    restore(globalThis, 'CSSStyleSheet', cssStyleSheetDescriptor);
    restore(SVGElement.prototype, 'getBBox', getBBoxDescriptor);
    restore(
      SVGElement.prototype,
      'getComputedTextLength',
      getComputedTextLengthDescriptor,
    );
  });

  it('parses, sanitizes and renders a real flowchart', async () => {
    const { default: mermaid } = await import('mermaid');
    mermaid.initialize({ startOnLoad: false, securityLevel: 'strict' });

    const source = 'flowchart TD\nA[Start] --> B[Ready]';
    const parsed = await mermaid.parse(source, { suppressErrors: false });
    const { svg } = await mermaid.render('mermaid-dependency-smoke', source);

    expect(parsed).toMatchObject({ diagramType: expect.stringContaining('flowchart') });
    expect(svg).toContain('<svg');
    expect(svg).toContain('Start');
    expect(svg).toContain('Ready');
  });
});
