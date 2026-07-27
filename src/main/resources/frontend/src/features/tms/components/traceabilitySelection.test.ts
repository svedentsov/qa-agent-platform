import { describe, expect, it } from 'vitest';
import type { KnowledgePage } from '../../knowledge/types/knowledgeApiTypes';
import type { TraceabilityLinkDto } from '../api/traceabilityApi';
import { excludeLinkedKnowledgePages, getLinkedKnowledgePageIds } from './traceabilitySelection';

const link = (
  externalId: string | undefined,
  sourceSystem = 'KNOWLEDGE_BASE'
): TraceabilityLinkDto => ({
  id: crypto.randomUUID(),
  sourceEntityType: 'TEST_CASE',
  sourceEntityId: crypto.randomUUID(),
  targetEntityType: 'DOCUMENT',
  targetEntityId: crypto.randomUUID(),
  linkType: 'DERIVED_FROM',
  strength: 1,
  confidence: 1,
  isManual: true,
  createdAt: '2026-07-27T00:00:00Z',
  createdBy: 'qa-platform-owner',
  document: {
    id: crypto.randomUUID(),
    externalId,
    title: 'Источник',
    documentType: 'REQUIREMENT',
    sourceSystem,
    sourceUrl: null,
  },
});

const page = (id: string): KnowledgePage & { id: string } => ({
  id,
  title: `Страница ${id}`,
  content: '',
});

describe('traceability selection', () => {
  it('extracts only exact Knowledge external IDs', () => {
    expect(Array.from(getLinkedKnowledgePageIds([
      link('knowledge-a'),
      link('file-a', 'FILE'),
      link(undefined),
    ]))).toEqual(['knowledge-a']);
  });

  it('removes an already linked page while preserving unrelated pages', () => {
    expect(excludeLinkedKnowledgePages(
      [page('knowledge-a'), page('knowledge-b')],
      [link('knowledge-a')]
    ).map((item) => item.id)).toEqual(['knowledge-b']);
  });
});
