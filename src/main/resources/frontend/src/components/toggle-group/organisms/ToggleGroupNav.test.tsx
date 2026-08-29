import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Tabs } from '../../Tabs';
import { ToggleGroupNav } from './ToggleGroupNav';

describe('ToggleGroupNav', () => {
  it('exposes positive and zero tab values to the shared count badge styles', () => {
    const { container } = render(
      <ToggleGroupNav
        as="div"
        activeItemId="all"
        variant="plain"
        inset="none"
        indicator={false}
      >
        <Tabs
          ariaLabel="Фильтр статусов"
          tabs={[
            { id: 'all', label: 'Все', count: 12 },
            { id: 'empty', label: 'Без результатов', count: 0 },
          ]}
          activeTab="all"
          onChange={vi.fn()}
        />
      </ToggleGroupNav>,
    );

    const positiveCount = screen.getByText('12');
    const zeroCount = screen.getByText('0');
    expect(positiveCount.getAttribute('data-count-positive')).toBe('true');
    expect(zeroCount.getAttribute('data-count-positive')).toBe('false');
    const navigation = container.querySelector('[data-toggle-group-nav="true"]');
    expect(navigation?.contains(positiveCount)).toBe(true);
    expect(navigation?.contains(zeroCount)).toBe(true);
  });

  it('renders accessible underline navigation with a shared moving indicator', () => {
    const { container } = render(
      <ToggleGroupNav
        activeItemId="overview"
        ariaLabel="Разделы аудита"
        contentRole="tablist"
        indicatorCacheKey="test-navigation"
      >
        <a
          href="#overview"
          role="tab"
          aria-selected="true"
          data-highlight-id="overview"
          data-state="active"
        >
          Обзор
        </a>
        <a
          href="#history"
          role="tab"
          aria-selected="false"
          data-highlight-id="history"
          data-state="inactive"
        >
          Аудиты
        </a>
      </ToggleGroupNav>,
    );

    const navigation = screen.getByRole('navigation', { name: 'Разделы аудита' });
    expect(screen.getByRole('tablist', { name: 'Разделы аудита' })).not.toBeNull();
    expect(navigation.getAttribute('data-toggle-group-nav')).toBe('true');
    expect(navigation.querySelector('[aria-hidden="true"]')).not.toBeNull();
    expect(container.querySelector('[data-toggle-group-nav-scroller="true"]')).not.toBeNull();
  });

  it('aligns the underline to text content without shrinking adjacent hit targets', async () => {
    const rectangle = (left: number, width: number): DOMRect => ({
      x: left,
      y: 0,
      left,
      top: 0,
      right: left + width,
      bottom: 48,
      width,
      height: 48,
      toJSON: () => ({}),
    });
    const rectSpy = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function measureElement(this: HTMLElement) {
        if (this.dataset.highlightId === 'overview') return rectangle(40, 80);
        if (this.getAttribute('role') === 'tablist') return rectangle(10, 200);
        return rectangle(0, 0);
      });
    const testStyles = document.createElement('style');
    testStyles.textContent = '[data-highlight-id="overview"] { padding-left: 12px; padding-right: 12px; }';
    document.head.append(testStyles);

    try {
      const { container } = render(
        <ToggleGroupNav
          activeItemId="overview"
          ariaLabel="Разделы аудита"
          contentRole="tablist"
        >
          <a
            href="#overview"
            role="tab"
            aria-selected="true"
            data-highlight-id="overview"
          >
            <span>Обзор</span>
          </a>
        </ToggleGroupNav>,
      );

      const indicator = container.querySelector<HTMLElement>('[aria-hidden="true"]')!;
      await waitFor(() => {
        expect(getComputedStyle(indicator).transform).toBe('translateX(42px)');
        expect(getComputedStyle(indicator).width).toBe('56px');
      });
    } finally {
      testStyles.remove();
      rectSpy.mockRestore();
    }
  });

  it('animates a remounted route from the previously selected position', async () => {
    const rectangle = (left: number, width: number): DOMRect => ({
      x: left,
      y: 0,
      left,
      top: 0,
      right: left + width,
      bottom: 48,
      width,
      height: 48,
      toJSON: () => ({}),
    });
    const rectSpy = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function measureElement(this: HTMLElement) {
        if (this.dataset.highlightId === 'overview') return rectangle(20, 50);
        if (this.dataset.highlightId === 'history') return rectangle(120, 70);
        if (this.getAttribute('role') === 'tablist') return rectangle(10, 300);
        return rectangle(0, 0);
      });

    const navigation = (activeItemId: 'overview' | 'history') => (
      <ToggleGroupNav
        activeItemId={activeItemId}
        ariaLabel="Разделы аудита"
        contentRole="tablist"
        indicatorCacheKey="route-navigation-no-flight"
      >
        <a
          href="#overview"
          role="tab"
          aria-selected={activeItemId === 'overview'}
          data-highlight-id="overview"
        >
          <span>Обзор</span>
        </a>
        <a
          href="#history"
          role="tab"
          aria-selected={activeItemId === 'history'}
          data-highlight-id="history"
        >
          <span>Аудиты</span>
        </a>
      </ToggleGroupNav>
    );

    try {
      const firstMount = render(navigation('overview'));
      await waitFor(() => {
        const indicator = firstMount.container.querySelector<HTMLElement>('[aria-hidden="true"]')!;
        expect(getComputedStyle(indicator).transform).toBe('translateX(10px)');
      });

      firstMount.rerender(navigation('history'));
      await waitFor(() => {
        const indicator = firstMount.container.querySelector<HTMLElement>('[aria-hidden="true"]')!;
        expect(getComputedStyle(indicator).transform).toBe('translateX(110px)');
        expect(getComputedStyle(indicator).transition).toContain('transform 0.3s');
      });
      firstMount.unmount();

      const secondMount = render(navigation('overview'));
      const remountedIndicator = secondMount.container.querySelector<HTMLElement>(
        '[aria-hidden="true"]',
      )!;
      expect(getComputedStyle(remountedIndicator).transform).toBe('translateX(110px)');
      expect(getComputedStyle(remountedIndicator).transition).toBe('none');
      await waitFor(() => {
        expect(getComputedStyle(remountedIndicator).transform).toBe('translateX(10px)');
        expect(getComputedStyle(remountedIndicator).transition).toContain('transform 0.3s');
      });
    } finally {
      rectSpy.mockRestore();
    }
  });

  it('uses the vertical mouse wheel for horizontal overflow and releases it at the edges', async () => {
    const onChange = vi.fn();
    const tabs = [
      { id: 'all', label: 'Все' },
      { id: 'attention', label: 'Требуют внимания' },
      { id: 'review', label: 'Ручная проверка' },
      { id: 'resolved', label: 'Решено' },
    ];
    const { container, rerender } = render(
      <ToggleGroupNav
        as="div"
        activeItemId="all"
        variant="plain"
        inset="none"
        indicator={false}
      >
        <Tabs tabs={tabs} activeTab="all" onChange={onChange} />
      </ToggleGroupNav>,
    );

    const root = container.querySelector<HTMLElement>('[data-toggle-group-nav="true"]')!;
    const scroller = container.querySelector<HTMLElement>(
      '[data-toggle-group-nav-scroller="true"]',
    )!;
    Object.defineProperties(scroller, {
      clientWidth: { configurable: true, value: 220 },
      scrollLeft: { configurable: true, value: 0, writable: true },
      scrollWidth: { configurable: true, value: 640 },
      scrollTo: {
        configurable: true,
        value: vi.fn((options: ScrollToOptions) => {
          scroller.scrollLeft = Number(options.left ?? 0);
          fireEvent.scroll(scroller);
        }),
      },
    });
    const tabButtons = screen.getAllByRole('tab');
    tabButtons.forEach((tab, index) => {
      Object.defineProperties(tab, {
        offsetLeft: { configurable: true, value: index * 160 },
        offsetWidth: { configurable: true, value: 160 },
      });
    });

    fireEvent.scroll(scroller);
    await waitFor(() => expect(root.getAttribute('data-overflow-end')).toBe('true'));
    fireEvent.wheel(scroller, { deltaY: 80 });
    expect(scroller.scrollLeft).toBe(80);
    expect(root.getAttribute('data-overflow-start')).toBe('true');

    fireEvent.wheel(scroller, { deltaX: 80 });
    expect(scroller.scrollLeft).toBe(160);
    expect(root.getAttribute('data-overflow-start')).toBe('true');

    scroller.scrollLeft = 420;
    fireEvent.scroll(scroller);
    const edgeWheel = new WheelEvent('wheel', {
      bubbles: true,
      cancelable: true,
      deltaY: 80,
    });
    scroller.dispatchEvent(edgeWheel);
    expect(scroller.scrollLeft).toBe(420);
    expect(edgeWheel.defaultPrevented).toBe(false);

    rerender(
      <ToggleGroupNav
        as="div"
        activeItemId="review"
        variant="plain"
        inset="none"
        indicator={false}
      >
        <Tabs tabs={tabs} activeTab="review" onChange={onChange} />
      </ToggleGroupNav>,
    );

    await waitFor(() => expect(scroller.scrollLeft).toBeLessThan(420));
    const viewportStart = scroller.scrollLeft;
    const viewportEnd = viewportStart + scroller.clientWidth;
    expect(tabButtons[1].offsetLeft + tabButtons[1].offsetWidth).toBeGreaterThan(viewportStart);
    expect(tabButtons[2].offsetLeft).toBeGreaterThanOrEqual(viewportStart);
    expect(tabButtons[2].offsetLeft + tabButtons[2].offsetWidth).toBeLessThanOrEqual(viewportEnd);
    expect(tabButtons[3].offsetLeft).toBeLessThan(viewportEnd);
  });
});
