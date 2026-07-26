import { expect, test, type Page } from '@playwright/test';

interface CspViolation {
  effectiveDirective: string;
  route: string;
  sample: string;
  sourceFile: string;
}

interface StyledElement {
  attributes: string;
  context: string;
  descriptor: string;
  route: string;
  style: string;
}

interface TabsterHost {
  descriptor: string;
  route: string;
  tabster: string;
}

const username = process.env.QA_CSP_PROBE_USERNAME;
const password = process.env.QA_CSP_PROBE_PASSWORD;
const strictCspReportOnly = [
  "default-src 'self'",
  "base-uri 'self'",
  "object-src 'none'",
  "frame-ancestors 'none'",
  "form-action 'self'",
  "script-src 'self'",
  "style-src 'self'",
  "style-src-elem 'self' 'unsafe-inline'",
  "style-src-attr 'report-sample'",
  "img-src 'self' data: blob:",
  "font-src 'self' data:",
  "connect-src 'self'",
  "worker-src 'self' blob:",
].join('; ');

const routes = [
  '/welcome',
  '/chat',
  '/agents',
  '/agentops/metrics-hub',
  '/ai-agent-testing',
  '/ai-agent-testing/scenarios',
  '/ai-agent-testing/scenario-coverage-matrix',
  '/schedule',
  '/audit',
  '/users',
  '/access',
  '/integrations',
  '/settings',
  '/pipelines',
  '/models',
  '/knowledge',
  '/tms/new',
];

const installStrictCspProbe = async (page: Page): Promise<void> => {
  await page.route('**/*', async (route) => {
    if (route.request().resourceType() !== 'document') {
      await route.continue();
      return;
    }

    const response = await route.fetch();
    await route.fulfill({
      response,
      headers: {
        ...response.headers(),
        'content-security-policy-report-only': strictCspReportOnly,
      },
    });
  });

  await page.addInitScript(() => {
    const probeWindow = window as typeof window & { __qaCspViolations?: Omit<CspViolation, 'route'>[] };
    probeWindow.__qaCspViolations = [];
    document.addEventListener('securitypolicyviolation', (event) => {
      if (event.effectiveDirective !== 'style-src-attr') {
        return;
      }
      probeWindow.__qaCspViolations?.push({
        effectiveDirective: event.effectiveDirective,
        sample: event.sample,
        sourceFile: event.sourceFile,
      });
    });
  });
};

const readRouteEvidence = async (
  page: Page,
  route: string,
): Promise<{ styledElements: StyledElement[]; tabsterHosts: TabsterHost[]; violations: CspViolation[] }> => page.evaluate((currentRoute) => {
  const probeWindow = window as typeof window & { __qaCspViolations?: Omit<CspViolation, 'route'>[] };
  const routeViolations = probeWindow.__qaCspViolations ?? [];
  probeWindow.__qaCspViolations = [];
  const describeElement = (element: Element | null): string => {
    if (!element) return '';
    return [
      element.tagName.toLowerCase(),
      element.id ? `#${element.id}` : '',
      ...Array.from(element.classList).slice(0, 3).map((className) => `.${className}`),
    ].join('');
  };
  const styledElements = Array.from(document.querySelectorAll<HTMLElement>('[style]')).map((element) => {
    const relevantAttributes = Array.from(element.attributes)
      .filter(({ name }) => name !== 'style' && (name.startsWith('data-') || name.startsWith('aria-') || name === 'role'))
      .slice(0, 8)
      .map(({ name, value }) => `${name}=${JSON.stringify(value)}`)
      .join(' ');
    return {
      attributes: relevantAttributes,
      context: [element, element.parentElement, element.parentElement?.parentElement ?? null]
        .map(describeElement)
        .filter(Boolean)
        .join(' > '),
      descriptor: describeElement(element),
      route: currentRoute,
      style: element.getAttribute('style') ?? '',
    };
  });

  return {
    styledElements,
    tabsterHosts: Array.from(document.querySelectorAll<HTMLElement>('[data-tabster]')).map((element) => ({
      descriptor: describeElement(element),
      route: currentRoute,
      tabster: element.getAttribute('data-tabster') ?? '',
    })),
    violations: routeViolations.map((violation) => ({
      ...violation,
      route: currentRoute,
    })),
  };
}, route);

const proveCssomDynamicStyleSupport = async (page: Page): Promise<void> => {
  const result = await page.evaluate(async () => {
    const probeWindow = window as typeof window & { __qaCspViolations?: Omit<CspViolation, 'route'>[] };
    probeWindow.__qaCspViolations = [];

    const stylesheet = Array.from(document.styleSheets).find((candidate) => {
      if (!candidate.href || new URL(candidate.href).origin !== window.location.origin) {
        return false;
      }
      try {
        void candidate.cssRules;
        return true;
      } catch {
        return false;
      }
    });
    if (!stylesheet) {
      return { color: '', inlineStyle: true, violations: ['same-origin stylesheet not found'] };
    }

    const ruleIndex = stylesheet.insertRule('.qa-csp-cssom-proof {}', stylesheet.cssRules.length);
    const rule = stylesheet.cssRules[ruleIndex] as CSSStyleRule;
    rule.style.setProperty('color', 'rgb(1, 2, 3)');

    const element = document.createElement('div');
    element.className = 'qa-csp-cssom-proof';
    document.body.append(element);
    const color = getComputedStyle(element).color;
    const inlineStyle = element.hasAttribute('style');
    element.remove();
    stylesheet.deleteRule(ruleIndex);

    await new Promise((resolve) => window.setTimeout(resolve, 50));
    return {
      color,
      inlineStyle,
      violations: probeWindow.__qaCspViolations?.map((violation) => violation.effectiveDirective) ?? [],
    };
  });

  expect(result).toEqual({
    color: 'rgb(1, 2, 3)',
    inlineStyle: false,
    violations: [],
  });
};

const proveFluentRuntimeStyleSupport = async (page: Page): Promise<void> => {
  const result = await page.evaluate(() => {
    const fluentButton = document.querySelector<HTMLElement>('.fui-Button');
    const fluentStylesheets = Array.from(document.styleSheets).filter(
      (stylesheet) => {
        const ownerNode = stylesheet.ownerNode as HTMLElement | null;
        return ownerNode?.tagName === 'STYLE'
          && ownerNode.hasAttribute('data-make-styles-bucket');
      },
    );
    const dynamicRuleCount = fluentStylesheets.reduce((count, stylesheet) => {
      try {
        return count + stylesheet.cssRules.length;
      } catch {
        return count;
      }
    }, 0);
    const computed = fluentButton ? getComputedStyle(fluentButton) : null;
    return {
      buttonCount: document.querySelectorAll('.fui-Button').length,
      buttonBorderStyle: computed?.borderStyle ?? '',
      buttonDisplay: computed?.display ?? '',
      dynamicRuleCount,
      dynamicStylesheetCount: fluentStylesheets.length,
    };
  });

  expect(result.buttonCount).toBeGreaterThan(0);
  expect(result.dynamicStylesheetCount).toBeGreaterThan(0);
  expect(result.dynamicRuleCount).toBeGreaterThan(0);
  expect(result.buttonBorderStyle).not.toBe('outset');
  expect(result.buttonDisplay).not.toBe('block');
};

const uniqueBy = <T>(items: T[], key: (item: T) => string): T[] => {
  const seen = new Set<string>();
  return items.filter((item) => {
    const itemKey = key(item);
    if (seen.has(itemKey)) return false;
    seen.add(itemKey);
    return true;
  });
};

test('authenticated Docker routes are compatible with strict style-src-attr CSP', async ({ page }) => {
  test.skip(!username || !password, 'Temporary CSP probe credentials were not supplied.');
  await installStrictCspProbe(page);

  const loginResponse = await page.goto('/login');
  const enforcedPolicy = loginResponse?.headers()['content-security-policy'] ?? '';
  expect(enforcedPolicy).toContain("style-src-elem 'self' 'unsafe-inline'");
  expect(enforcedPolicy).toContain("style-src-attr 'none'");
  expect(enforcedPolicy).not.toContain("style-src-attr 'unsafe-inline'");
  await page.locator('#auth-username').fill(username!);
  await page.locator('#auth-password').fill(password!);
  await page.getByRole('button', { name: /войти/i }).click();
  await expect(page).toHaveURL(/\/welcome(?:[/?#]|$)/);

  const initialEvidence = await readRouteEvidence(page, '/welcome');
  await proveCssomDynamicStyleSupport(page);

  const violations: CspViolation[] = [...initialEvidence.violations];
  const styledElements: StyledElement[] = [];
  const tabsterHosts: TabsterHost[] = [...initialEvidence.tabsterHosts];
  for (const route of routes) {
    await page.evaluate((targetRoute) => {
      window.history.pushState({}, '', targetRoute);
      window.dispatchEvent(new PopStateEvent('popstate'));
    }, route);
    await expect(page).toHaveURL(new RegExp(`${route.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?:[?#]|$)`));
    await expect(page.locator('#app-root')).not.toBeEmpty();
    await page.waitForTimeout(750);
    if (route === '/agentops/metrics-hub') {
      await proveFluentRuntimeStyleSupport(page);
    }
    const evidence = await readRouteEvidence(page, route);
    violations.push(...evidence.violations);
    styledElements.push(...evidence.styledElements);
    tabsterHosts.push(...evidence.tabsterHosts);
  }

  const uniqueStyledElements = uniqueBy(
    styledElements,
    (item) => `${item.descriptor}|${item.style}`,
  );
  const uniqueViolations = uniqueBy(
    violations,
    (item) => `${item.effectiveDirective}|${item.sample}|${item.sourceFile}`,
  );
  if (styledElements.length > 0) {
    const routeCounts = styledElements.reduce<Record<string, number>>((counts, item) => {
      counts[item.route] = (counts[item.route] ?? 0) + 1;
      return counts;
    }, {});
    const uniqueTabsterHosts = uniqueBy(
      tabsterHosts,
      (item) => `${item.descriptor}|${item.tabster}`,
    );
    console.info('CSP inline-style diagnostics', JSON.stringify({
      routeCounts,
      tabsterHostSamples: uniqueTabsterHosts.slice(0, 40),
    }, null, 2));
  }

  expect({
    styledElementCount: styledElements.length,
    styledElementSamples: uniqueStyledElements.slice(0, 25),
    violationCount: violations.length,
    violationSamples: uniqueViolations.slice(0, 25),
  }).toEqual({
    styledElementCount: 0,
    styledElementSamples: [],
    violationCount: 0,
    violationSamples: [],
  });
});
