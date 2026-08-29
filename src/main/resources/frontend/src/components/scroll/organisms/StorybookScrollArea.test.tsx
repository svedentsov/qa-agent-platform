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
});
