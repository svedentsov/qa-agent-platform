import type { Page } from '@playwright/test';

export const PUSH_QUALITY_RUNTIME_SCHEMA = 'push-quality-e2e-runtime-v2' as const;

export type PushQualityRuntimeProject = {
  id: string;
  name: string;
};

export type PushQualityRuntimeProfile = {
  id: string;
  profileFamilyId: string;
  projectId: string;
  name: string;
  version: number;
  defaultProfile: boolean;
  aiMode: string;
  evaluatorCodes: string[];
};

export type PushQualityRuntime = {
  schemaVersion: typeof PUSH_QUALITY_RUNTIME_SCHEMA;
  projects: PushQualityRuntimeProject[];
  evaluationProfiles: PushQualityRuntimeProfile[];
};

type PublicationResponse = {
  publication?: {
    bindings?: Array<{ evaluatorCode?: string }>;
  };
};

const apiJson = async <T>(page: Page, path: string): Promise<T> => {
  const response = await page.request.get(path, {
    headers: { Accept: 'application/json' },
  });
  if (!response.ok()) {
    throw new Error(`GET ${path} failed with status ${response.status()}`);
  }
  return await response.json() as T;
};

const loadProfiles = async (
  page: Page,
  project: PushQualityRuntimeProject,
): Promise<PushQualityRuntimeProfile[]> => {
  const profiles = await apiJson<Array<Omit<PushQualityRuntimeProfile, 'evaluatorCodes'>>>(
    page,
    `/api/v1/projects/${project.id}/push-evaluation-profiles`,
  );
  return Promise.all(profiles.map(async profile => {
    const publicationPath = `/api/v1/projects/${project.id}`
      + `/push-evaluation-profiles/${profile.id}/versions/${profile.version}`
      + '/evaluator-publication';
    const publicationResponse = await page.request.get(publicationPath, {
      headers: { Accept: 'application/json' },
    });
    if (!publicationResponse.ok()) {
      throw new Error(
        `GET ${publicationPath} failed with status ${publicationResponse.status()}`,
      );
    }
    const publication = await publicationResponse.json() as PublicationResponse;
    const evaluatorCodes = (publication.publication?.bindings ?? [])
      .map(binding => binding.evaluatorCode)
      .filter((code): code is string => Boolean(code));
    return { ...profile, evaluatorCodes };
  }));
};

export const loadPushQualityRuntime = async (
  page: Page,
  requiredProjectNames: readonly string[] = ['PCQG E2E Project A'],
): Promise<PushQualityRuntime> => {
  const projects = await apiJson<PushQualityRuntimeProject[]>(
    page,
    '/api/v1/push-quality/projects',
  );
  const selectedProjects = requiredProjectNames.map(name => {
    const project = projects.find(candidate => candidate.name === name);
    if (!project) {
      throw new Error(`Required Push Quality project is not accessible: ${name}`);
    }
    return project;
  });
  const profileGroups = await Promise.all(
    selectedProjects.map(project => loadProfiles(page, project)),
  );
  return {
    schemaVersion: PUSH_QUALITY_RUNTIME_SCHEMA,
    projects: selectedProjects,
    evaluationProfiles: profileGroups.flat(),
  };
};

export const requirePushQualityProject = (
  runtime: PushQualityRuntime,
  name: string,
): PushQualityRuntimeProject => {
  const project = runtime.projects.find(candidate => candidate.name === name);
  if (!project) {
    throw new Error(`Required Push Quality project is missing: ${name}`);
  }
  return project;
};

export const requirePushQualityProfile = (
  runtime: PushQualityRuntime,
  predicate: (profile: PushQualityRuntimeProfile) => boolean,
  description: string,
): PushQualityRuntimeProfile => {
  const profile = runtime.evaluationProfiles.find(predicate);
  if (!profile) {
    throw new Error(`Required Push Quality profile is missing: ${description}`);
  }
  return profile;
};
