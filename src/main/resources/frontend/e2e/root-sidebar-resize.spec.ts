import { expect, test, type Page } from '@playwright/test';

const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const installUiContractMocks = async (page: Page) => {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());

    if (pathname === '/api/v1/auth/me' && request.method() === 'GET') {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          user: {
            userId: 'sidebar-admin',
            username: 'sidebar.admin@example.test',
            displayName: 'Администратор',
            email: 'sidebar.admin@example.test',
            roles: ['ADMIN'],
            permissions: ['PLATFORM_USE'],
            mustChangePassword: false,
          },
        }),
      });
      return;
    }

    await route.fulfill({ status: 200, headers, body: '[]' });
  });
};

const dragToX = async (page: Page, handle: ReturnType<Page['locator']>, targetX: number) => {
  const handleBox = await handle.boundingBox();
  if (!handleBox) throw new Error('Sidebar resize handle is not visible');

  await page.mouse.move(handleBox.x + handleBox.width / 2, handleBox.y + 80);
  await page.mouse.down();
  await page.mouse.move(targetX, handleBox.y + 80, { steps: 6 });
  await page.mouse.up();
};

test.beforeEach(async ({ page }) => {
  await installUiContractMocks(page);
  await page.setViewportSize({ width: 1280, height: 520 });
  await page.goto('/assets/docs');
});

test('Storybook scrollbar is flush with the panel edge and leaves the resize handle operable', async ({ page }) => {
  const handle = page.locator('[data-sidebar-resize-handle="true"]');
  const sidebar = handle.locator('..');
  const scrollArea = page.locator('[data-storybook-scroll-area="true"]');
  const scrollbar = page.locator('[data-storybook-scrollbar="vertical"]');
  const thumb = page.locator('[data-storybook-scroll-thumb="true"]');
  await expect(handle).toBeVisible();
  await scrollArea.hover();
  await expect(scrollbar).toBeVisible();

  const sidebarBefore = await sidebar.boundingBox();
  const scrollAreaBox = await scrollArea.boundingBox();
  const scrollbarBox = await scrollbar.boundingBox();
  const thumbBox = await thumb.boundingBox();
  const handleBefore = await handle.boundingBox();

  expect(sidebarBefore).not.toBeNull();
  expect(scrollAreaBox).not.toBeNull();
  expect(scrollbarBox).not.toBeNull();
  expect(thumbBox).not.toBeNull();
  expect(handleBefore).not.toBeNull();
  expect(Math.round(scrollbarBox?.width ?? 0)).toBe(9);
  expect(Math.round(handleBefore?.width ?? 0)).toBe(10);
  const handleStyles = await handle.evaluate((element) => {
    const style = getComputedStyle(element);
    return {
      right: style.right,
      zIndex: style.zIndex,
      transitionProperty: style.transitionProperty,
      transitionDuration: style.transitionDuration,
      transitionTimingFunction: style.transitionTimingFunction,
    };
  });
  expect(handleStyles).toEqual({
    right: '-7px',
    zIndex: '100',
    transitionProperty: 'opacity',
    transitionDuration: '0.2s',
    transitionTimingFunction: 'ease-in-out',
  });
  const scrollbarEdgeOffset = (scrollAreaBox?.x ?? 0) + (scrollAreaBox?.width ?? 0)
    - (scrollbarBox?.x ?? 0) - (scrollbarBox?.width ?? 0);
  const panelBorderOffset = (sidebarBefore?.x ?? 0) + (sidebarBefore?.width ?? 0)
    - (scrollbarBox?.x ?? 0) - (scrollbarBox?.width ?? 0);
  const thumbEdgeOffset = (scrollAreaBox?.x ?? 0) + (scrollAreaBox?.width ?? 0)
    - (thumbBox?.x ?? 0) - (thumbBox?.width ?? 0);
  const resizeHandleCenterClearance = (handleBefore?.x ?? 0) + (handleBefore?.width ?? 0) / 2
    - (thumbBox?.x ?? 0) - (thumbBox?.width ?? 0);
  expect(Math.round(scrollbarEdgeOffset)).toBe(0);
  expect(Math.round(panelBorderOffset)).toBe(1);
  expect(Math.round(thumbEdgeOffset)).toBe(0);
  expect(resizeHandleCenterClearance).toBeGreaterThanOrEqual(3);

  const resizedTargetX = (sidebarBefore?.x ?? 0) + (sidebarBefore?.width ?? 240) + 80;
  await dragToX(page, handle, resizedTargetX);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(
    Math.round(resizedTargetX - (sidebarBefore?.x ?? 0))
  );
});

test('vertical scrollbar matches the Fluent UI Storybook appearance and hover timing', async ({ page }) => {
  const scrollArea = page.locator('[data-storybook-scroll-area="true"]');
  const scrollbar = page.locator('[data-storybook-scrollbar="vertical"]');
  const thumb = page.locator('[data-storybook-scroll-thumb="true"]');

  await scrollArea.hover();
  await expect(scrollbar).toBeVisible();
  await expect(thumb).toBeVisible();

  const styles = await scrollbar.evaluate((element) => {
    const trackStyle = getComputedStyle(element);
    const thumbElement = element.querySelector<HTMLElement>('[data-storybook-scroll-thumb="true"]');
    if (!thumbElement) throw new Error('Scrollbar thumb is missing');
    const thumbStyle = getComputedStyle(thumbElement);

    return {
      track: {
        width: trackStyle.width,
        paddingLeft: trackStyle.paddingLeft,
        paddingRight: trackStyle.paddingRight,
        marginTop: trackStyle.marginTop,
        marginBottom: trackStyle.marginBottom,
        borderRadius: trackStyle.borderRadius,
        userSelect: trackStyle.userSelect,
        touchAction: trackStyle.touchAction,
        backgroundColor: trackStyle.backgroundColor,
        transitionDuration: trackStyle.transitionDuration,
      },
      thumb: {
        width: thumbStyle.width,
        backgroundColor: thumbStyle.backgroundColor,
        opacity: thumbStyle.opacity,
        borderRadius: thumbStyle.borderRadius,
        transitionDuration: thumbStyle.transitionDuration,
      },
    };
  });

  expect(styles.track).toEqual({
    width: '9px',
    paddingLeft: '3px',
    paddingRight: '0px',
    marginTop: '3px',
    marginBottom: '3px',
    borderRadius: '9px',
    userSelect: 'none',
    touchAction: 'none',
    backgroundColor: 'rgba(0, 0, 0, 0)',
    transitionDuration: '0.2s',
  });
  expect(styles.thumb).toEqual({
    width: '6px',
    backgroundColor: 'rgb(92, 104, 112)',
    opacity: '0.5',
    borderRadius: '9px',
    transitionDuration: '0.2s',
  });

  await thumb.hover();
  await expect.poll(() => thumb.evaluate((element) => getComputedStyle(element).opacity)).toBe('0.8');

  const viewport = scrollArea.locator('[data-radix-scroll-area-viewport]');
  await viewport.evaluate((element) => { element.scrollTop = 0; });
  await scrollArea.hover();
  await page.mouse.wheel(0, 240);
  await expect.poll(() => viewport.evaluate((element) => element.scrollTop)).toBeGreaterThan(0);

  await viewport.evaluate((element) => { element.scrollTop = 0; });
  await thumb.hover();
  const thumbBox = await thumb.boundingBox();
  if (!thumbBox) throw new Error('Scrollbar thumb is not visible');
  await page.mouse.move(thumbBox.x + thumbBox.width / 2, thumbBox.y + thumbBox.height / 2);
  await page.mouse.down();
  await page.mouse.move(thumbBox.x + thumbBox.width / 2, thumbBox.y + thumbBox.height / 2 + 80, { steps: 6 });
  await page.mouse.up();
  await expect.poll(() => viewport.evaluate((element) => element.scrollTop)).toBeGreaterThan(0);

  await page.mouse.move(800, 400);
  await page.waitForTimeout(300);
  await expect(scrollbar).toBeVisible();
  await expect(scrollbar).toBeHidden({ timeout: 1_000 });
});

test('double click resets a custom width and then collapses at the default width', async ({ page }) => {
  const handle = page.locator('[data-sidebar-resize-handle="true"]');
  const sidebar = handle.locator('..');

  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(240);
  await handle.press('ArrowRight');
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(256);

  await handle.dblclick();
  await expect(page.locator('html')).not.toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(240);

  await handle.dblclick();
  await expect(page.locator('html')).toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(49);
  await expect(handle).toHaveAttribute('aria-valuetext', 'Меню свёрнуто');
});

test('navigation labels have no independent reveal animation', async ({ page }) => {
  const leafLabel = page.getByRole('button', { name: 'Чаты' }).getByText('Чаты', { exact: true });
  const groupLabel = page.getByRole('button', { name: 'Расписание' }).getByText('Расписание', { exact: true });

  await expect(leafLabel).toBeVisible();
  await expect(groupLabel).toBeVisible();

  const labelStyles = await Promise.all([leafLabel, groupLabel].map((label) => label.evaluate((element) => {
    const style = getComputedStyle(element);
    return {
      clipPath: style.clipPath,
      transitionDuration: style.transitionDuration,
    };
  })));

  expect(labelStyles).toEqual([
    { clipPath: 'none', transitionDuration: '0s' },
    { clipPath: 'none', transitionDuration: '0s' },
  ]);
});

test('header and footer content have no independent reveal animation', async ({ page }) => {
  const headerInfo = page.getByText('QA Agent Platform', { exact: true }).locator('..');
  const footerInfo = page
    .getByRole('button', { name: 'Меню пользователя' })
    .getByText('Администратор', { exact: true })
    .locator('..');

  await expect(headerInfo).toBeVisible();
  await expect(footerInfo).toBeVisible();

  const contentStyles = await Promise.all([headerInfo, footerInfo].map((element) => element.evaluate((node) => {
    const style = getComputedStyle(node);
    return {
      clipPath: style.clipPath,
      transitionDuration: style.transitionDuration,
    };
  })));

  expect(contentStyles).toEqual([
    { clipPath: 'none', transitionDuration: '0s' },
    { clipPath: 'none', transitionDuration: '0s' },
  ]);
});

test('compact overlay remains resizable by dragging on small screens', async ({ page }) => {
  const html = page.locator('html');
  const handle = page.locator('[data-sidebar-resize-handle="true"]');
  const content = page.locator('[data-root-sidebar-content="true"]');

  await page.setViewportSize({ width: 800, height: 520 });
  await expect(html).toHaveClass(/sidebar-collapsed/);
  await expect(handle).toBeVisible();
  await expect.poll(async () => Math.round((await content.boundingBox())?.width ?? 0)).toBe(49);

  await dragToX(page, handle, 300);
  await expect(html).not.toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await content.boundingBox())?.width ?? 0)).toBe(300);

  await dragToX(page, handle, 20);
  await expect(html).toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await content.boundingBox())?.width ?? 0)).toBe(49);

  await page.setViewportSize({ width: 600, height: 520 });
  await expect(handle).toBeVisible();
  await dragToX(page, handle, 360);
  await expect(html).not.toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await content.boundingBox())?.width ?? 0)).toBe(360);
  await expect(page.getByRole('button', { name: 'Чаты' }).getByText('Чаты', { exact: true })).toBeVisible();
});

test('drag gesture collapses, expands and springs back from an invalid width', async ({ page }) => {
  const handle = page.locator('[data-sidebar-resize-handle="true"]');
  const sidebar = handle.locator('..');
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(240);

  const invalidHandleBox = await handle.boundingBox();
  if (!invalidHandleBox) throw new Error('Sidebar resize handle is not visible');
  await page.mouse.move(
    invalidHandleBox.x + invalidHandleBox.width / 2,
    invalidHandleBox.y + 80
  );
  await page.mouse.down();
  await page.mouse.move(160, invalidHandleBox.y + 80, { steps: 6 });

  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(232);
  await expect(handle).toHaveAttribute('data-resize-intent', 'snap-back');

  await page.mouse.up();
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(240);
  await expect(handle).toHaveAttribute('data-resize-intent', 'resize');

  const collapseHandleBox = await handle.boundingBox();
  if (!collapseHandleBox) throw new Error('Sidebar resize handle is not visible before collapse');
  await page.mouse.move(
    collapseHandleBox.x + collapseHandleBox.width / 2,
    collapseHandleBox.y + 80
  );
  await page.mouse.down();
  await page.mouse.move(20, collapseHandleBox.y + 80, { steps: 6 });

  await expect(page.locator('html')).toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(49);
  const compactButton = page.getByRole('button', { name: 'Чаты' });
  await expect(compactButton).toBeVisible();
  await expect.poll(async () => Math.round((await compactButton.boundingBox())?.width ?? 0)).toBe(48);
  await expect(handle).toHaveAttribute('data-resize-intent', 'collapse');

  await page.mouse.move(160, collapseHandleBox.y + 80, { steps: 6 });
  await expect(page.locator('html')).not.toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(232);
  await expect(handle).toHaveAttribute('data-resize-intent', 'snap-back');

  await page.mouse.move(20, collapseHandleBox.y + 80, { steps: 6 });
  await expect(page.locator('html')).toHaveClass(/sidebar-collapsed/);
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(49);
  await page.mouse.up();

  await expect(handle).toBeVisible();
  await expect(handle).toHaveAttribute('aria-valuetext', 'Меню свёрнуто');

  const collapsedHandleBox = await handle.boundingBox();
  if (!collapsedHandleBox) throw new Error('Collapsed sidebar resize handle is not visible');
  const collapsedSidebarBox = await sidebar.boundingBox();
  if (!collapsedSidebarBox) throw new Error('Collapsed sidebar is not visible');
  const collapsedStartX = collapsedHandleBox.x + collapsedHandleBox.width / 2;

  await page.mouse.move(collapsedStartX, collapsedHandleBox.y + 80);
  await page.mouse.down();
  await page.mouse.move(collapsedStartX + 29, collapsedHandleBox.y + 80, { steps: 4 });
  await expect(handle).toHaveAttribute('aria-valuenow', '0');
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(
    Math.round(collapsedSidebarBox.width)
  );
  await page.mouse.up();

  const expandHandleBox = await handle.boundingBox();
  if (!expandHandleBox) throw new Error('Collapsed sidebar resize handle is not visible');
  const expandStartX = expandHandleBox.x + expandHandleBox.width / 2;
  const expandTargetX = expandStartX + 40;
  const rawExpandWidth = expandTargetX - collapsedSidebarBox.x;
  const expectedElasticWidth = Math.round(rawExpandWidth + (240 - rawExpandWidth) * 0.9);

  await page.mouse.move(expandStartX, expandHandleBox.y + 80);
  await page.mouse.down();
  await page.mouse.move(expandTargetX, expandHandleBox.y + 80, { steps: 5 });
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(
    expectedElasticWidth
  );
  await expect(handle).toHaveAttribute('data-resize-intent', 'snap-back');

  await page.mouse.up();
  await expect.poll(async () => Math.round((await sidebar.boundingBox())?.width ?? 0)).toBe(240);
  await expect(handle).toHaveAttribute('data-resize-intent', 'resize');
});
