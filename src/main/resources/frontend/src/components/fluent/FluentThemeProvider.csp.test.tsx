import {
  Accordion,
  AccordionHeader,
  AccordionItem,
  AccordionPanel,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  ProgressBar,
  Tab,
  TabList,
} from '@fluentui/react-components';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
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

  it('does not copy the full-page layout class onto portal content', async () => {
    const { container } = render(
      <FluentThemeProvider className="fluent-migration-scope">
        <Menu>
          <MenuTrigger>
            <button type="button">Экспорт</button>
          </MenuTrigger>
          <MenuPopover>
            <MenuList>
              <MenuItem>Скачать CSV</MenuItem>
            </MenuList>
          </MenuPopover>
        </Menu>
      </FluentThemeProvider>,
    );

    const rootProvider = container.querySelector<HTMLElement>('.fluent-migration-scope');
    expect(rootProvider).not.toBeNull();
    const rootLayoutClass = Array.from(rootProvider!.classList).find((className) =>
      className.startsWith('qa-csp-ds-'),
    );
    expect(rootLayoutClass).toBeDefined();

    fireEvent.click(screen.getByRole('button', { name: 'Экспорт' }));

    const menu = await screen.findByRole('menu');
    const nestedPortalProviders = Array.from(
      rootProvider!.querySelectorAll<HTMLElement>('.fui-FluentProvider'),
    ).filter((provider) => provider.contains(menu));
    expect(nestedPortalProviders).toHaveLength(0);

    const menuPopover = menu.parentElement;
    expect(menuPopover?.classList.contains('fluent-migration-scope')).toBe(false);
    expect(menuPopover?.classList.contains(rootLayoutClass!)).toBe(false);
  });
});
