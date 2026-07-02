import { canonicalDomainCode, canonicalDomainCodes } from '../utils/metricDomains';

export { canonicalDomainCode };

export const stripEmpty = (params: object): Record<string, unknown> =>
  Object.fromEntries(
    Object.entries(params)
      .map(([key, value]) => [key, typeof value === 'string' ? value.trim() : value])
      .filter(([, value]) => value !== undefined && value !== null && value !== '')
  );

export const withQueryString = (endpoint: string, params: object): string => {
  const queryParams = new URLSearchParams();
  Object.entries(stripEmpty(params)).forEach(([key, value]) => {
    queryParams.append(key, String(value));
  });
  const query = queryParams.toString();
  return query ? `${endpoint}?${query}` : endpoint;
};

const canonicalDomainParam = (value?: string | null): string | undefined => {
  const code = canonicalDomainCode(value);
  return code && code !== 'all' ? code : undefined;
};

export const withCanonicalDomainParams = <T extends object>(query: T): T => {
  const typedQuery = query as T & { domain?: unknown; domainCode?: unknown };
  return {
    ...query,
    domain: typeof typedQuery.domain === 'string' ? canonicalDomainParam(typedQuery.domain) : typedQuery.domain,
    domainCode: typeof typedQuery.domainCode === 'string' ? canonicalDomainParam(typedQuery.domainCode) : typedQuery.domainCode,
  } as T;
};

export const withCanonicalDomainPayload = <T extends { domain?: string | null; domainCode?: string | null; domains?: string[] | null; parentCode?: string | null; code?: string | null }>(
  payload: T
): T => ({
  ...payload,
  domain: typeof payload.domain === 'string' ? canonicalDomainCode(payload.domain) : payload.domain,
  domainCode: typeof payload.domainCode === 'string' ? canonicalDomainCode(payload.domainCode) : payload.domainCode,
  domains: Array.isArray(payload.domains) ? canonicalDomainCodes(payload.domains) : payload.domains,
  parentCode: typeof payload.parentCode === 'string' ? canonicalDomainCode(payload.parentCode) || null : payload.parentCode,
  code: typeof payload.code === 'string' ? canonicalDomainCode(payload.code) : payload.code,
});
