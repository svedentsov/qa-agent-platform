import type { PushProjectDictionaryType } from './pushProfileApi';

export const pushProfileKeys = {
  root: (projectId: string) => ['push-profile-v1', projectId] as const,
  catalog: (projectId: string) => (
    ['push-profile-v1', projectId, 'catalog'] as const
  ),
  capabilities: (projectId: string) => (
    ['push-profile-v1', projectId, 'capabilities'] as const
  ),
  families: (projectId: string) => (
    ['push-profile-v1', projectId, 'families'] as const
  ),
  draft: (projectId: string, draftId: string) => (
    ['push-profile-v1', projectId, 'draft', draftId] as const
  ),
  prompt: (projectId: string, draftId: string) => (
    ['push-profile-v1', projectId, 'draft', draftId, 'prompt'] as const
  ),
  versions: (projectId: string, familyId: string) => (
    ['push-profile-v1', projectId, 'family', familyId, 'versions'] as const
  ),
  audits: (projectId: string, familyId: string, page: number, size: number) => (
    ['push-profile-v1', projectId, 'family', familyId, 'audits', page, size] as const
  ),
  version: (projectId: string, familyId: string, version: number) => (
    ['push-profile-v1', projectId, 'family', familyId, 'version', version] as const
  ),
  dictionaries: (projectId: string) => (
    ['push-profile-v1', projectId, 'dictionaries'] as const
  ),
  dictionaryVersions: (
    projectId: string,
    type: PushProjectDictionaryType,
  ) => ['push-profile-v1', projectId, 'dictionaries', type, 'versions'] as const,
};
