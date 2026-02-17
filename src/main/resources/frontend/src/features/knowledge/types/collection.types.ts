/**
 * Типы для работы с коллекциями базы знаний
 */

export type CollectionStatus = 'ACTIVE' | 'ARCHIVED';

export type ItemType = 'PAGE' | 'FILE';

export interface KnowledgeCollection {
  id: string;
  name: string;
  description?: string;
  status: CollectionStatus;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  totalItems: number;
  indexedCount: number;
}

export interface CreateCollectionRequest {
  name: string;
  description?: string;
}

export interface AddItemToCollectionRequest {
  itemId: string;
  itemType: ItemType;
}

export interface UpdateCollectionRequest {
  name: string;
  description?: string;
}
