import { render, waitFor } from '@testing-library/react';
import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  ProgressBar,
  Tab,
  TabList,
} from '@fluentui/react-components';
import { describe, expect, it } from 'vitest';
import { FluentThemeProvider } from './FluentThemeProvider';

describe('FluentThemeProvider CSP style adapter', () => {
  it('moves Fluent and Tabster dynamic styles into CSSOM classes', async () => {
    const { container } = render(
      <FluentThemeProvider>
        <ProgressBar value={0.25} aria-label="Progress" />
        <TabList selectedValue="first">
          <Tab value="first">First</Tab>
          <Tab value="second">Second</Tab>
        </TabList>
        <Accordion collapsible defaultOpenItems={['details']}>
          <AccordionItem value="details">
            <AccordionHeader>Details</AccordionHeader>
            <AccordionPanel>Content</AccordionPanel>
          </AccordionItem>
        </Accordion>
      </FluentThemeProvider>,
    );

    expect(container.querySelector('[style]')).toBeNull();

    const progressFill = container.querySelector('.fui-ProgressBar__bar');
    expect(progressFill?.className).toContain('qa-csp-ds-');
    expect(getComputedStyle(progressFill!).width).toBe('25%');

    const selectedTab = container.querySelector('[role="tab"][aria-selected="true"]');
    expect(selectedTab?.className).toContain('qa-csp-ds-');
    expect(getComputedStyle(selectedTab!).getPropertyValue('--fui-Tab__indicator--scale')).toBe('1');

    const accordionChevron = container.querySelector('.fui-AccordionHeader__expandIcon svg');
    expect(accordionChevron?.classList.toString()).toContain('qa-csp-ds-');
    expect(getComputedStyle(accordionChevron!).transform).toBe('rotate(90deg)');

    await waitFor(() => {
      expect(document.querySelector('[data-tabster-dummy]')).not.toBeNull();
    });
    const tabsterDummies = Array.from(document.querySelectorAll<HTMLElement>('[data-tabster-dummy]'));
    expect(tabsterDummies.length).toBeGreaterThan(0);
    tabsterDummies.forEach((dummy) => {
      expect(dummy.classList.contains('qa-tabster-dummy')).toBe(true);
      expect(dummy.hasAttribute('style')).toBe(false);
    });
  });
});
