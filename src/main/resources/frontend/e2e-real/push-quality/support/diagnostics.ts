import type { Request } from '@playwright/test';

/**
 * Navigating between a Push Quality run and AgentOps can cancel the dashboard's
 * in-flight, read-only trend refresh. Chromium reports that expected lifecycle
 * cancellation as a failed request even though no server or product error
 * occurred.
 */
export const isExpectedPushTrendNavigationAbort = (
  request: Request,
): boolean => {
  if (
    request.method() !== 'GET'
    || request.failure()?.errorText !== 'net::ERR_ABORTED'
  ) {
    return false;
  }
  return /^\/api\/v1\/projects\/[0-9a-f-]{36}\/push-evaluations\/trends$/i
    .test(new URL(request.url()).pathname);
};
