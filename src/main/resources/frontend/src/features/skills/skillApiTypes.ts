export type SkillSourceType = 'manual' | 'url' | 'runtime';
export type SkillStatus = 'active' | 'archived' | 'disabled';
export type SkillValidationStatus = 'valid' | 'warning' | 'invalid';

export interface SkillSummary {
    id: string;
    slug: string;
    name: string;
    description: string;
    status: SkillStatus;
    visibility: 'workspace' | 'private';
    sourceType: SkillSourceType;
    sourceUrl?: string | null;
    sourceHost?: string | null;
    currentVersionId?: string | null;
    currentVersionNumber?: number | null;
    contentHash?: string | null;
    validationStatus?: SkillValidationStatus | null;
    attachedAgentsCount: number;
    createdAt: string;
    updatedAt: string;
}

export interface SkillVersion {
    id: string;
    skillId: string;
    versionNumber: number;
    summary: string;
    skillMd: string;
    contentHash: string;
    validationStatus: SkillValidationStatus;
    validationErrors: string[];
    createdAt: string;
}

export interface SkillFile {
    id?: string;
    skillVersionId?: string;
    path: string;
    mimeType: string;
    sizeBytes?: number;
    sha256?: string;
    contentText: string;
    executable?: boolean;
}

export interface SkillBinding {
    id: string;
    customAgentId: string;
    skillId: string;
    pinnedVersionId?: string | null;
    sortOrder: number;
    enabled: boolean;
    createdAt: string;
    updatedAt: string;
}

export interface SkillDetail {
    skill: SkillSummary;
    currentVersion?: SkillVersion | null;
    versions: SkillVersion[];
    files: SkillFile[];
    bindings: SkillBinding[];
}

export interface SkillImportPreview {
    previewToken?: string | null;
    sourceType: SkillSourceType;
    sourceUrl: string;
    resolvedUrl?: string | null;
    sourceHost?: string | null;
    slug?: string | null;
    name?: string | null;
    description?: string | null;
    skillMd?: string | null;
    contentHash?: string | null;
    validationStatus: SkillValidationStatus;
    warnings: string[];
    files: SkillFile[];
    blocked: boolean;
    errorCode?: string | null;
    errorMessage?: string | null;
    expiresAt?: string | null;
}

export interface SkillRunSnapshot {
    id: string;
    runId: string;
    customAgentId?: string | null;
    skillId: string;
    skillVersionId: string;
    contentHash: string;
    truncated: boolean;
    appliedAt: string;
}

export interface CreateSkillRequest {
    slug?: string;
    name: string;
    description?: string;
    skillMd: string;
    files?: Array<Pick<SkillFile, 'path' | 'mimeType' | 'contentText'> & { executable?: boolean }>;
}

export interface UpdateSkillRequest {
    name?: string;
    description?: string;
    status?: string;
    visibility?: string;
}

export interface CreateSkillVersionRequest {
    skillMd: string;
    files?: Array<Pick<SkillFile, 'path' | 'mimeType' | 'contentText'> & { executable?: boolean }>;
    summary?: string;
}

export interface UpdateAgentSkillBindingsRequest {
    skills: Array<{
        skillId: string;
        enabled?: boolean;
        pinnedVersionId?: string | null;
    }>;
}
