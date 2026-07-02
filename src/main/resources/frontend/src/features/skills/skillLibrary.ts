import { api } from '../../api';
import type {
  CreateSkillRequest,
  CreateSkillVersionRequest,
  SkillDetail,
  SkillFile,
  SkillImportPreview,
  SkillSourceType,
  SkillStatus,
  SkillSummary,
  SkillValidationStatus,
} from './skillApiTypes';
import type {
  ChatSkillMention,
} from '../../types';

export type { SkillImportPreview };

export interface SkillRecord {
  id: string;
  slug: string;
  name: string;
  description: string;
  skillMd: string;
  sourceType: SkillSourceType;
  sourceUrl?: string;
  sourceHost?: string;
  status: SkillStatus;
  visibility: 'workspace' | 'private';
  version: string;
  versionId?: string;
  contentHash?: string;
  validationStatus: SkillValidationStatus;
  validationMessages: string[];
  attachedAgentsCount: number;
  files: SkillFile[];
  versions: SkillDetail['versions'];
  bindings: SkillDetail['bindings'];
  createdAt: string;
  updatedAt: string;
}

export type SkillInput = CreateSkillRequest;
export type SkillVersionInput = CreateSkillVersionRequest;

export const SKILLS_CHANGED_EVENT = 'agents.skills.changed';

let cachedSkills: SkillRecord[] = [];

const emitChanged = () => {
  if (typeof window === 'undefined') {
    return;
  }
  window.dispatchEvent(new Event(SKILLS_CHANGED_EVENT));
};

export const slugifySkill = (value: string) => {
  const slug = value
    .trim()
    .toLowerCase()
    .replace(/[^\p{L}\p{N}_-]+/gu, '-')
    .replace(/-+/g, '-')
    .replace(/^-|-$/g, '');
  return slug || `skill-${Date.now()}`;
};

export const createSkillTemplate = (name: string, description: string) => {
  const slug = slugifySkill(name);
  return [
    '---',
    `name: ${slug}`,
    `description: ${description || 'Используйте, когда задаче нужны отдельные инструкции skill.'}`,
    '---',
    '',
    `# ${name || 'Новый скил'}`,
    '',
    '## Когда использовать',
    '',
    'Используйте этот skill, когда...',
    '',
    '## Инструкции',
    '',
    '- Сначала прочитайте контекст задачи.',
    '- Применяйте эти инструкции только когда они релевантны.',
  ].join('\n');
};

const parseFrontMatterValue = (content: string, key: string) => {
  const match = content.match(new RegExp(`^${key}:\\s*(.+)$`, 'im'));
  return match?.[1]?.trim().replace(/^['"]|['"]$/g, '') ?? '';
};

export const inferSkillMetadata = (content: string, fallbackName = '') => {
  const nameFromFrontMatter = parseFrontMatterValue(content, 'name');
  const descriptionFromFrontMatter = parseFrontMatterValue(content, 'description');
  const heading = content.match(/^#\s+(.+)$/m)?.[1]?.trim() ?? '';
  const name = nameFromFrontMatter || heading || fallbackName || 'Импортированный скил';
  return {
    name,
    description: descriptionFromFrontMatter,
    slug: slugifySkill(nameFromFrontMatter || name),
  };
};

const summaryToRecord = (summary: SkillSummary): SkillRecord => ({
  id: summary.id,
  slug: summary.slug,
  name: summary.name,
  description: summary.description || '',
  skillMd: '',
  sourceType: summary.sourceType,
  sourceUrl: summary.sourceUrl || undefined,
  sourceHost: summary.sourceHost || undefined,
  status: summary.status,
  visibility: summary.visibility,
  version: String(summary.currentVersionNumber ?? 0),
  versionId: summary.currentVersionId || undefined,
  contentHash: summary.contentHash || undefined,
  validationStatus: summary.validationStatus || 'warning',
  validationMessages: [],
  attachedAgentsCount: summary.attachedAgentsCount ?? 0,
  files: [],
  versions: [],
  bindings: [],
  createdAt: summary.createdAt,
  updatedAt: summary.updatedAt,
});

const detailToRecord = (detail: SkillDetail): SkillRecord => ({
  ...summaryToRecord(detail.skill),
  skillMd: detail.currentVersion?.skillMd || '',
  version: String(detail.currentVersion?.versionNumber ?? detail.skill.currentVersionNumber ?? 0),
  versionId: detail.currentVersion?.id || detail.skill.currentVersionId || undefined,
  contentHash: detail.currentVersion?.contentHash || detail.skill.contentHash || undefined,
  validationStatus: detail.currentVersion?.validationStatus || detail.skill.validationStatus || 'warning',
  validationMessages: detail.currentVersion?.validationErrors || [],
  files: detail.files || [],
  versions: detail.versions || [],
  bindings: detail.bindings || [],
});

const updateCache = (records: SkillRecord[]) => {
  cachedSkills = records.sort((left, right) => right.updatedAt.localeCompare(left.updatedAt));
  emitChanged();
  return cachedSkills;
};

const upsertCache = (record: SkillRecord) => {
  const next = cachedSkills.some((skill) => skill.id === record.id)
    ? cachedSkills.map((skill) => (skill.id === record.id ? record : skill))
    : [record, ...cachedSkills];
  updateCache(next);
  return record;
};

export const readSkills = (): SkillRecord[] => cachedSkills;

export const loadSkills = async (params?: { status?: string; sourceType?: string; query?: string }) => {
  const summaries = await api.getSkills({ ...params, limit: 200 });
  return updateCache(summaries.map(summaryToRecord));
};

export const findSkill = (id: string | null | undefined) => {
  if (!id) {
    return null;
  }
  return cachedSkills.find((skill) => skill.id === id) ?? null;
};

export const getSkillDetail = async (id: string) => {
  const detail = await api.getSkill(id);
  return upsertCache(detailToRecord(detail));
};

export const saveSkill = async (input: SkillInput): Promise<SkillRecord> => {
  const detail = await api.createSkill(input);
  return upsertCache(detailToRecord(detail));
};

export const saveSkillVersion = async (skillId: string, input: SkillVersionInput): Promise<SkillRecord> => {
  const detail = await api.createSkillVersion(skillId, input);
  return upsertCache(detailToRecord(detail));
};

export const updateSkillMetadata = async (
  skillId: string,
  input: { name?: string; description?: string; status?: string; visibility?: string }
) => {
  const detail = await api.updateSkill(skillId, input);
  return upsertCache(detailToRecord(detail));
};

export const archiveSkill = async (id: string) => {
  await api.archiveSkill(id);
  cachedSkills = cachedSkills.map((skill) => (
    skill.id === id ? { ...skill, status: 'archived', updatedAt: new Date().toISOString() } : skill
  ));
  emitChanged();
};

export const previewSkillImport = (url: string) => api.previewSkillImport(url);

export const commitSkillImport = async (previewToken: string, overrides?: { slug?: string; name?: string; description?: string }) => {
  const detail = await api.commitSkillImport({ previewToken, ...overrides });
  return upsertCache(detailToRecord(detail));
};

export const skillsToMentions = (skillIds: string[]): ChatSkillMention[] => {
  const byId = new Map(cachedSkills.map((skill) => [skill.id, skill]));
  return skillIds
    .map((id) => byId.get(id))
    .filter((skill): skill is SkillRecord => Boolean(skill && skill.skillMd))
    .map((skill) => ({
      id: skill.id,
      name: skill.name,
      description: skill.description,
      skillMd: skill.skillMd,
      sourceUrl: skill.sourceUrl,
      version: skill.version,
      versionId: skill.versionId,
      contentHash: skill.contentHash,
      validationStatus: skill.validationStatus,
      sourceType: skill.sourceType,
      files: skill.files,
    }));
};
