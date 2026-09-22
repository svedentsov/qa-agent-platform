import { useQuery, useQueries } from '@tanstack/react-query';
import {
  getPushProfileCapabilities,
  getPushProfileCatalog,
  getPushProfileDraft,
  getPushProfileVersion,
  listPushProfileFamilies,
  listAllPushProfileVersions,
  listPushProjectDictionaries,
  listPushProjectDictionaryVersions,
  type PushProjectDictionaryType,
} from './pushProfileApi';
import { pushProfileKeys } from './pushProfileQueryKeys';

const enabledProject = (projectId: string) => Boolean(projectId);

export const usePushProfileFoundation = (projectId: string) => {
  const catalog = useQuery({
    queryKey: pushProfileKeys.catalog(projectId),
    queryFn: () => getPushProfileCatalog(projectId),
    enabled: enabledProject(projectId),
    staleTime: 5 * 60_000,
  });
  const capabilities = useQuery({
    queryKey: pushProfileKeys.capabilities(projectId),
    queryFn: () => getPushProfileCapabilities(projectId),
    enabled: enabledProject(projectId),
  });
  return { catalog, capabilities };
};

export const usePushProfileFamilies = (projectId: string) => useQuery({
  queryKey: pushProfileKeys.families(projectId),
  queryFn: () => listPushProfileFamilies(projectId),
  enabled: enabledProject(projectId),
});

export const usePushProfileDraftResources = (
  projectId: string,
  draftId: string,
) => {
  const draft = useQuery({
    queryKey: pushProfileKeys.draft(projectId, draftId),
    queryFn: () => getPushProfileDraft(projectId, draftId),
    enabled: enabledProject(projectId) && Boolean(draftId),
  });
  const familyId = draft.data?.resource.profileFamilyId ?? '';
  const versions = useQuery({
    queryKey: pushProfileKeys.versions(projectId, familyId),
    queryFn: ({ signal }) => listAllPushProfileVersions(projectId, familyId, signal),
    enabled: enabledProject(projectId) && Boolean(familyId),
  });
  return { draft, versions };
};

export const usePushProfileVersionResources = (
  projectId: string,
  familyId: string,
  version: number,
) => {
  const detail = useQuery({
    queryKey: pushProfileKeys.version(projectId, familyId, version),
    queryFn: () => getPushProfileVersion(projectId, familyId, version),
    enabled: enabledProject(projectId) && Boolean(familyId) && version > 0,
  });
  const versions = useQuery({
    queryKey: pushProfileKeys.versions(projectId, familyId),
    queryFn: ({ signal }) => listAllPushProfileVersions(projectId, familyId, signal),
    enabled: enabledProject(projectId) && Boolean(familyId),
  });
  return { detail, versions };
};

export const usePushProjectDictionaryResources = (
  projectId: string,
  types: PushProjectDictionaryType[],
  enabled: boolean,
) => {
  const state = useQuery({
    queryKey: pushProfileKeys.dictionaries(projectId),
    queryFn: () => listPushProjectDictionaries(projectId),
    enabled: enabledProject(projectId) && enabled,
  });
  const versions = useQueries({
    queries: types.map((type) => ({
      queryKey: pushProfileKeys.dictionaryVersions(projectId, type),
      queryFn: () => listPushProjectDictionaryVersions(projectId, type),
      enabled: enabledProject(projectId) && enabled,
    })),
  });
  return { state, versions };
};
