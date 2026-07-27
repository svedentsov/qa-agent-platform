import type { KnowledgePage } from '../../knowledge/types/knowledgeApiTypes';
import type { TraceabilityLinkDto } from '../api/traceabilityApi';

export const getLinkedKnowledgePageIds = (links: TraceabilityLinkDto[]): Set<string> => {
  return new Set(
    links
      .filter((link) => link.document?.sourceSystem === 'KNOWLEDGE_BASE')
      .map((link) => link.document?.externalId?.trim())
      .filter((id): id is string => Boolean(id))
  );
};

export const excludeLinkedKnowledgePages = <T extends KnowledgePage & { id: string }>(
  pages: T[],
  links: TraceabilityLinkDto[]
): T[] => {
  const linkedIds = getLinkedKnowledgePageIds(links);
  return pages.filter((page) => !linkedIds.has(page.id));
};
