import React from 'react';
import { cleanup, render } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { StorybookScrollArea } from './StorybookScrollArea';

describe('StorybookScrollArea', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders the shared narrow native scrollbar used by the main sidebar', () => {
    const { container } = render(
      <StorybookScrollArea>
        <div>Content</div>
      </StorybookScrollArea>,
    );

    const root = container.querySelector('[data-storybook-scroll-area="true"]');
    expect(root?.getAttribute('data-scrollbar-orientation')).toBe('vertical');
    expect(root?.firstElementChild?.getAttribute('data-native-scrollbar-appearance')).toBe('compact');
  });

  it('can expose the matching native horizontal scrollbar for wide tables', () => {
    const { container } = render(
      <StorybookScrollArea showHorizontalScrollbar>
        <div>Content</div>
      </StorybookScrollArea>,
    );

    const root = container.querySelector('[data-storybook-scroll-area="true"]');
    expect(root?.getAttribute('data-scrollbar-orientation')).toBe('both');
    expect(root?.firstElementChild?.getAttribute('data-native-scrollbar-appearance')).toBe('compact');
  });

  it('keeps horizontal overflow shadows outside the moving viewport', () => {
    const { container } = render(
      <StorybookScrollArea
        showHorizontalScrollbar
        showHorizontalOverflowShadows
      >
        <div>Content</div>
      </StorybookScrollArea>,
    );

    const root = container.querySelector('[data-storybook-scroll-area="true"]');
    const viewport = root?.querySelector('[data-native-scrollbar-appearance="compact"]');

    expect(viewport).toBe(root?.firstElementChild);
    expect(root?.querySelector('[data-scroll-shadow="left"]')).toBeTruthy();
    expect(root?.querySelector('[data-scroll-shadow="right"]')).toBeTruthy();
  });

  it('keeps an optional footer inside the scroll-area frame', () => {
    const { container } = render(
      <StorybookScrollArea footer={<div data-testid="table-footer">Footer</div>}>
        <div>Content</div>
      </StorybookScrollArea>,
    );

    const root = container.querySelector('[data-storybook-scroll-area="true"]');
    const footer = container.querySelector('[data-testid="table-footer"]');

    expect(root?.getAttribute('data-scroll-area-has-footer')).toBe('true');
    expect(footer?.parentElement).toBe(root);
  });
});
