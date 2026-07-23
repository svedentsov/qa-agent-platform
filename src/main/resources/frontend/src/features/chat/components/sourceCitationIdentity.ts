import type { SourceCitation } from '../../../types';

export type SourceCitationIdentity = {
  citationId?: string;
  evidenceId?: string;
  sourceId?: string;
  versionId?: string;
  contentHash?: string;
};

export type SourceCitationTransportStatus = 'UNVERIFIED' | undefined;

const metadataText = (source: SourceCitation, ...keys: string[]): string | undefined => {
  for (const key of keys) {
    const value = source.metadata?.[key];
    if (typeof value === 'string' && value.trim()) return value.trim();
    if (typeof value === 'number' && Number.isFinite(value)) return String(value);
  }
  return undefined;
};

export const sourceCitationIdentity = (source: SourceCitation): SourceCitationIdentity => ({
  citationId: metadataText(source, 'citationId', 'citation_id'),
  evidenceId: metadataText(source, 'evidenceId', 'evidence_id'),
  sourceId: metadataText(source, 'sourceId', 'source_id'),
  versionId: metadataText(source, 'versionId', 'version_id'),
  contentHash: metadataText(source, 'contentHash', 'content_hash'),
});

export const sourceCitationTransportStatus = (source: SourceCitation): SourceCitationTransportStatus => (
  source.metadata?.transportValidationStatus === 'UNVERIFIED' ? 'UNVERIFIED' : undefined
);

export const abbreviatedIdentity = (value?: string): string | undefined => {
  if (!value) return undefined;
  return value.length > 16 ? `${value.slice(0, 8)}…${value.slice(-4)}` : value;
};
