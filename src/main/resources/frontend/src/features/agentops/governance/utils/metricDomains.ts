import type { MetricDomainRowDto } from '../types';

export type MetricDomainOption = {
  value: string;
  label: string;
  count?: number;
  type?: string;
  status?: string;
};

type BuildMetricDomainOptionsConfig = {
  includeFacetOnly?: boolean;
};

const DOMAIN_TYPE_LABELS: Record<string, string> = {
  business: 'Бизнес',
  technical: 'Технический',
  internal: 'Внутренний',
};

export const canonicalDomainCode = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

export const canonicalDomainCodes = (values?: Array<string | null | undefined> | null): string[] => {
  const codes = new Set<string>();
  (values ?? []).forEach((value) => {
    const code = canonicalDomainCode(value);
    if (code) {
      codes.add(code);
    }
  });
  return Array.from(codes);
};

export const displayDomainName = (code?: string | null, fallback?: string | null): string => {
  const label = fallback?.trim();
  if (label) {
    return label;
  }
  return canonicalDomainCode(code);
};

export const domainTypeForCode = (_code?: string | null, fallback?: string | null): string => {
  const normalizedFallback = fallback?.trim().toLowerCase();
  return normalizedFallback || 'business';
};

export const displayDomainTypeLabel = (type?: string | null): string => {
  const normalized = type?.trim().toLowerCase() ?? '';
  return DOMAIN_TYPE_LABELS[normalized] ?? type?.trim() ?? '';
};

export const domainOptionFromRow = (domain: MetricDomainRowDto, count?: number): MetricDomainOption => {
  const value = canonicalDomainCode(domain.domainCode);
  const type = domainTypeForCode(value, domain.domainType);
  return {
    value,
    label: displayDomainName(value, domain.domainName),
    count: count ?? domain.activeMetricCount,
    type,
    status: domain.status,
  };
};

export const buildMetricDomainOptions = (
  domains: MetricDomainRowDto[] = [],
  facets: Array<{ value: string; count: number }> = [],
  config: BuildMetricDomainOptionsConfig = {}
): MetricDomainOption[] => {
  const includeFacetOnly = config.includeFacetOnly ?? true;
  const facetCounts = new Map<string, number>();
  facets.forEach((facet) => {
    const code = canonicalDomainCode(facet.value);
    if (code) {
      facetCounts.set(code, (facetCounts.get(code) ?? 0) + facet.count);
    }
  });

  const byCode = new Map<string, MetricDomainOption>();
  domains.forEach((domain) => {
    const option = domainOptionFromRow(domain, facetCounts.get(canonicalDomainCode(domain.domainCode)));
    if (option.value) {
      byCode.set(option.value, option);
    }
  });

  if (includeFacetOnly) {
    facetCounts.forEach((count, code) => {
      if (!byCode.has(code)) {
        byCode.set(code, {
          value: code,
          label: code,
          count,
        });
      }
    });
  }

  return Array.from(byCode.values()).sort((left, right) => left.label.localeCompare(right.label, 'ru'));
};

export const buildMetricDomainRows = (
  domains: MetricDomainRowDto[] = [],
  facets: Array<{ value: string; count: number }> = []
): MetricDomainRowDto[] => {
  const facetCounts = new Map<string, number>();
  facets.forEach((facet) => {
    const code = canonicalDomainCode(facet.value);
    if (code) {
      facetCounts.set(code, (facetCounts.get(code) ?? 0) + facet.count);
    }
  });

  return domains
    .map((domain) => {
      const code = canonicalDomainCode(domain.domainCode);
      const type = domainTypeForCode(code, domain.domainType);
      const parentCode = canonicalDomainCode(domain.parentDomainCode);
      return {
        ...domain,
        domainCode: code,
        domainName: displayDomainName(code, domain.domainName),
        domainType: type,
        domainTypeLabel: domain.domainTypeLabel || displayDomainTypeLabel(type),
        parentDomainCode: parentCode || null,
        parentDomainName: parentCode ? displayDomainName(parentCode, domain.parentDomainName) : domain.parentDomainName,
        activeMetricCount: Math.max(domain.activeMetricCount ?? 0, facetCounts.get(code) ?? 0),
        status: domain.status || 'active',
      };
    })
    .filter((domain) => Boolean(domain.domainCode))
    .sort((left, right) => displayDomainName(left.domainCode, left.domainName)
      .localeCompare(displayDomainName(right.domainCode, right.domainName), 'ru'));
};
