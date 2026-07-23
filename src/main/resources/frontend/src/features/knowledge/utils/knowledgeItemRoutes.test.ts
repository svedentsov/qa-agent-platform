import { describe, expect, it } from 'vitest';
import type { UnifiedItem } from '../types';
import { getKnowledgeItemEditHref } from './knowledgeItemRoutes';

const item = (id: string, type: UnifiedItem['type']): UnifiedItem => ({
  id,
  type,
  title: id,
  size: 0,
  status: 'SUCCESS',
  treeNodeId: `node-${id}`,
  parentTreeNodeId: null,
  treeDepth: 0,
  originalItem: {} as UnifiedItem['originalItem'],
});

describe('getKnowledgeItemEditHref', () => {
  it('keeps imported files on the file editor so saving versions the source', () => {
    expect(getKnowledgeItemEditHref(item('file-123', 'file')))
      .toBe('/knowledge/files/file-123/edit');
  });

  it('keeps standalone pages on the page editor', () => {
    expect(getKnowledgeItemEditHref(item('page-123', 'page')))
      .toBe('/knowledge/page-123/edit');
  });
});
