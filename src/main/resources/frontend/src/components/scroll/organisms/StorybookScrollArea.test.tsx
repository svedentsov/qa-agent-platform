import React from 'react';
import { cleanup, render } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { StorybookScrollArea } from './StorybookScrollArea';

describe('StorybookScrollArea', () => {
  afterEach(() => {
    cleanup();
  });

  it('renders the same vertical scrollbar used by the main sidebar', () => {
    const { container } = render(
      <StorybookScrollArea>
        <div>Content</div>
      </StorybookScrollArea>,
    );

    expect(
      container.querySelector('[data-storybook-scroll-area="true"]')?.getAttribute('data-scrollbar-orientation'),
    ).toBe('vertical');
  });

  it('can add a matching horizontal scrollbar for wide tables', () => {
    const { container } = render(
      <StorybookScrollArea showHorizontalScrollbar>
        <div>Content</div>
      </StorybookScrollArea>,
    );

    expect(
      container.querySelector('[data-storybook-scroll-area="true"]')?.getAttribute('data-scrollbar-orientation'),
    ).toBe('both');
  });
});
