import type { UnifiedItem } from '../types';

/**
 * Returns the editor that owns the selected item's durable content.
 *
 * Imported files also have a generated knowledge page, but editing that page bypasses
 * file storage and source-version registration. File actions must therefore stay on
 * the file editor route so saving creates a new immutable source version.
 */
export const getKnowledgeItemEditHref = (item: UnifiedItem): string => {
  if (item.type === 'folder') {
    return '/knowledge';
  }
  if (item.type === 'page') {
    return `/knowledge/${item.id}/edit`;
  }
  return `/knowledge/files/${item.id}/edit`;
};
