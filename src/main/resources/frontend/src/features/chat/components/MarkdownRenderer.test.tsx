import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { MarkdownRenderer } from './MarkdownRenderer';

describe('MarkdownRenderer', () => {
  beforeAll(() => {
    Object.defineProperty(globalThis, 'ResizeObserver', {
      configurable: true,
      value: class ResizeObserverMock {
        observe = vi.fn();
        unobserve = vi.fn();
        disconnect = vi.fn();
      },
    });
  });

  afterEach(() => {
    cleanup();
  });

  it('renders block markdown inside comparison table cells', () => {
    render(
      <MarkdownRenderer
        content={[
          '| Raw Markdown | Rendered |',
          '| --- | --- |',
          '| ```# Title``` | # Title |',
          '| ```- First\\n- Second``` | - First<br>- Second |',
          '| ```> Quote``` | > Quote |',
        ].join('\n')}
      />,
    );

    expect(screen.getByRole('heading', { name: 'Title', level: 1 })).toBeTruthy();
    expect(screen.getByText('First').closest('li')).toBeTruthy();
    expect(screen.getByText('Second').closest('li')).toBeTruthy();
    expect(screen.getByText('Quote').closest('blockquote')).toBeTruthy();
  });

  it('keeps nested tables intact when rendered examples contain pipes', () => {
    render(
      <MarkdownRenderer
        content={[
          '| Raw Markdown | Rendered |',
          '| --- | --- |',
          '| ```| A | B |\\n|---|---|\\n| 1 | 2 |``` | | A | B |\\n|---|---|\\n| 1 | 2 | |',
        ].join('\n')}
      />,
    );

    expect(screen.getAllByRole('table').length).toBeGreaterThanOrEqual(2);
    expect(screen.getAllByText('A').length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText('2').length).toBeGreaterThanOrEqual(1);
  });

  it('renders supported html fragments and admonition blocks safely', () => {
    render(
      <MarkdownRenderer
        content={[
          '<details><summary>Open</summary>Hidden **text**</details>',
          '',
          ':::warning',
          'Check this',
          ':::',
          '',
          '<sup>up</sup> and <sub>down</sub>',
        ].join('\n')}
      />,
    );

    expect(screen.getByText('Open').tagName).toBe('SUMMARY');
    expect(screen.getByText('Hidden')).toBeTruthy();
    expect(screen.getByText('Предупреждение')).toBeTruthy();
    expect(screen.getByText('Check this')).toBeTruthy();
    expect(screen.getByText('up').closest('sup')).toBeTruthy();
    expect(screen.getByText('down').closest('sub')).toBeTruthy();
  });

  it('ignores inline styles supplied by untrusted markdown', () => {
    render(
      <MarkdownRenderer
        content={'<div class="center" style="color: red; padding: 9999px; background: url(javascript:alert(1))">Safe content</div>'}
      />,
    );

    const markdownBlock = screen.getByText('Safe content').closest('div');
    expect(markdownBlock).toBeTruthy();
    expect(markdownBlock?.getAttribute('style')).toBeNull();
  });

  it('repairs footnote examples that were split by a comparison table pipe', () => {
    render(
      <MarkdownRenderer
        content={[
          '| Raw Markdown | Rendered |',
          '| --- | --- |',
          '| ```[^1]<br>[^1]: Footnote text``` | [^1] | [^1]: Footnote text |',
        ].join('\n')}
      />,
    );

    expect(screen.getByText('Footnotes')).toBeTruthy();
    expect(screen.getByText('Footnote text')).toBeTruthy();
  });

  it('renders GFM task lists as disabled checkboxes', () => {
    render(
      <MarkdownRenderer
        content={[
          '- [x] Done',
          '- [ ] Todo',
        ].join('\n')}
      />,
    );

    const checkboxes = screen.getAllByRole('checkbox') as HTMLInputElement[];
    expect(checkboxes).toHaveLength(2);
    expect(checkboxes[0].checked).toBe(true);
    expect(checkboxes[0].disabled).toBe(true);
    expect(checkboxes[1].checked).toBe(false);
  });

  it('disables links containing invisible or bidi control characters', () => {
    const { rerender } = render(
      <MarkdownRenderer content={'[source](http://localhost/knowledge/abc\u200B-def)'} />,
    );

    expect(screen.queryByRole('link')).toBeNull();
    expect(screen.getByText(/небезопасная ссылка/)).toBeTruthy();

    rerender(
      <MarkdownRenderer content={'[source](http://localhost/knowledge/abc\u202E-def)'} />,
    );

    expect(screen.queryByRole('link')).toBeNull();
    expect(screen.getByText(/небезопасная ссылка/)).toBeTruthy();
  });
});
