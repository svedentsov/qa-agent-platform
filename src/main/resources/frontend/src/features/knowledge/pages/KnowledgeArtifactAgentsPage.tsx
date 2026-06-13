import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { AlertTriangle, ArrowLeft, BarChart3, Bot, CheckCircle2, ExternalLink, GitCompare, History, ListFilter, Loader2, Plus, RefreshCcw, Save, Search, ShieldCheck, Sparkles, Trash2, Wrench } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import { useRouter } from '../../../hooks/useRouter';
import type {
    ArtifactAgentContract,
    ArtifactAgentFeatureFlag,
    ArtifactAgentReadinessReport,
    ArtifactAgentTemplateReadiness,
    ArtifactAgentRun,
    ArtifactAgentSkill,
    ArtifactAgentSkillVersion,
    ArtifactAgentSkillVersionChangeReport,
    ArtifactAgentTemplate,
    ArtifactAgentValidator,
    UpsertArtifactAgentSkillRequest,
    UpsertArtifactAgentTemplateRequest,
    UpsertArtifactAgentValidatorRequest,
} from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeArtifactAgentsPage.module.css';

type ActiveWorkspace = 'template' | 'skill' | 'validator';
type PageTab = 'templates' | 'skills' | 'validators' | 'statistics' | 'history';
type TemplateFilter = 'all' | 'issues' | 'disabled';
type JsonFieldKey =
    | 'template.inputPolicy'
    | 'template.reviewPolicy'
    | 'template.publishPolicy'
    | 'skill.inputContract'
    | 'skill.outputContract'
    | 'skill.examples'
    | 'skill.tests'
    | 'validator.ruleConfig'
    | 'validator.inputContract';

const pageTabFromValue = (value: string | null): PageTab => {
    if (value === 'skills' || value === 'validators' || value === 'statistics' || value === 'history') {
        return value;
    }
    return 'templates';
};

const workspaceForPageTab = (tab: PageTab): ActiveWorkspace | null => {
    if (tab === 'skills') {
        return 'skill';
    }
    if (tab === 'validators') {
        return 'validator';
    }
    if (tab === 'templates') {
        return 'template';
    }
    return null;
};

const getInitialPageTab = (): PageTab => {
    if (typeof window === 'undefined') {
        return 'catalog';
    }
    return pageTabFromValue(new URLSearchParams(window.location.search).get('tab'));
};

const getInitialWorkspace = (): ActiveWorkspace => workspaceForPageTab(getInitialPageTab()) ?? 'template';

const replacePageTabInUrl = (tab: PageTab) => {
    if (typeof window === 'undefined') {
        return;
    }
    const params = new URLSearchParams(window.location.search);
    params.set('tab', tab);
    const search = params.toString();
    const nextUrl = `${window.location.pathname}${search ? `?${search}` : ''}${window.location.hash}`;
    const state = window.history.state && typeof window.history.state === 'object'
        ? window.history.state
        : {};
    window.history.replaceState({ ...state, tab }, '', nextUrl);
};

interface TemplateForm {
    id?: string;
    key: string;
    name: string;
    description: string;
    artifactType: string;
    artifactContractId: string;
    inputPolicyText: string;
    reviewPolicyText: string;
    publishPolicyText: string;
    skillKeys: string[];
    validatorKeys: string[];
    enabled: boolean;
}

interface SkillForm {
    id?: string;
    key: string;
    name: string;
    description: string;
    skillType: string;
    status: string;
    version: string;
    instruction: string;
    inputContractText: string;
    outputContractText: string;
    examplesText: string;
    testsText: string;
    changelog: string;
}

interface ValidatorForm {
    id?: string;
    key: string;
    name: string;
    description: string;
    validatorType: string;
    severity: string;
    blocking: boolean;
    status: string;
    ruleConfigText: string;
    inputContractText: string;
}

const emptyTemplateForm = (): TemplateForm => ({
    key: '',
    name: '',
    description: '',
    artifactType: 'TABLE_DESCRIPTION_PAGE',
    artifactContractId: '',
    inputPolicyText: '{}',
    reviewPolicyText: '{"requiresApproval":true}',
    publishPolicyText: '{"target":"KNOWLEDGE_PAGE"}',
    skillKeys: [],
    validatorKeys: [],
    enabled: true,
});

const emptySkillForm = (): SkillForm => ({
    key: '',
    name: '',
    description: '',
    skillType: 'EXTRACTION',
    status: 'EXPERIMENTAL',
    version: '1.0.0',
    instruction: '',
    inputContractText: '{}',
    outputContractText: '{}',
    examplesText: '[]',
    testsText: '[]',
    changelog: '',
});

const emptyValidatorForm = (): ValidatorForm => ({
    key: '',
    name: '',
    description: '',
    validatorType: 'SCHEMA',
    severity: 'HIGH',
    blocking: true,
    status: 'EXPERIMENTAL',
    ruleConfigText: '{}',
    inputContractText: '{}',
});

const jsonText = (value: unknown, fallback = '{}') => JSON.stringify(value ?? JSON.parse(fallback), null, 2);

const safeParseObject = (value: string): Record<string, any> => {
    try {
        const parsed = JSON.parse(value || '{}');
        return parsed && !Array.isArray(parsed) && typeof parsed === 'object'
            ? parsed as Record<string, any>
            : {};
    } catch {
        return {};
    }
};

const errorStatus = (reason: unknown): number | null => {
    if (!reason || typeof reason !== 'object' || !('status' in reason)) {
        return null;
    }
    const status = Number((reason as { status?: unknown }).status);
    return Number.isFinite(status) ? status : null;
};

const parseObject = (value: string, label: string): Record<string, any> => {
    const parsed = JSON.parse(value || '{}');
    if (!parsed || Array.isArray(parsed) || typeof parsed !== 'object') {
        throw new Error(`${label}: нужен JSON-объект.`);
    }
    return parsed as Record<string, any>;
};

const parseArray = (value: string, label: string): any[] => {
    const parsed = JSON.parse(value || '[]');
    if (!Array.isArray(parsed)) {
        throw new Error(`${label}: нужен JSON-массив.`);
    }
    return parsed;
};

const templateToForm = (template: ArtifactAgentTemplate, skills: ArtifactAgentSkill[], validators: ArtifactAgentValidator[]): TemplateForm => ({
    id: template.id,
    key: template.key,
    name: template.name,
    description: template.description ?? '',
    artifactType: template.artifactType,
    artifactContractId: template.artifactContractId ?? '',
    inputPolicyText: jsonText(template.inputPolicy ?? {}),
    reviewPolicyText: jsonText(template.reviewPolicy ?? {}),
    publishPolicyText: jsonText(template.publishPolicy ?? {}),
    skillKeys: Array.isArray(template.skillKeys) ? template.skillKeys : skills.map(skill => skill.key),
    validatorKeys: Array.isArray(template.validatorKeys) ? template.validatorKeys : validators.map(validator => validator.key),
    enabled: template.enabled !== false,
});

const skillToForm = (skill: ArtifactAgentSkill): SkillForm => ({
    id: skill.id,
    key: skill.key,
    name: skill.name,
    description: skill.description ?? '',
    skillType: skill.skillType,
    status: skill.status,
    version: skill.latestVersion?.version ?? '1.0.0',
    instruction: skill.latestVersion?.instruction ?? '',
    inputContractText: jsonText(skill.inputContract ?? {}),
    outputContractText: jsonText(skill.outputContract ?? {}),
    examplesText: jsonText(skill.latestVersion?.examples ?? [], '[]'),
    testsText: jsonText(skill.latestVersion?.tests ?? [], '[]'),
    changelog: skill.latestVersion?.changelog ?? '',
});

const validatorToForm = (validator: ArtifactAgentValidator): ValidatorForm => ({
    id: validator.id,
    key: validator.key,
    name: validator.name,
    description: validator.description ?? '',
    validatorType: validator.validatorType,
    severity: validator.severity,
    blocking: Boolean(validator.blocking),
    status: validator.status,
    ruleConfigText: jsonText(validator.ruleConfig ?? {}),
    inputContractText: jsonText(validator.inputContract ?? {}),
});

const toggleKey = (keys: string[], key: string) => keys.includes(key)
    ? keys.filter(item => item !== key)
    : [...keys, key];

const SKILL_TYPE_OPTIONS = [
    { value: 'EXTRACTION', label: 'Извлечение' },
    { value: 'FORMATION', label: 'Формирование' },
    { value: 'FORMATTING', label: 'Форматирование' },
    { value: 'DOMAIN_RULE', label: 'Доменное правило' },
    { value: 'CITATION', label: 'Цитирование' },
    { value: 'PUBLISHING', label: 'Публикация' },
];

const VALIDATOR_TYPE_OPTIONS = [
    { value: 'SCHEMA', label: 'Схема' },
    { value: 'CITATION', label: 'Цитирование' },
    { value: 'COMPLETENESS', label: 'Полнота' },
    { value: 'CONSISTENCY', label: 'Согласованность' },
    { value: 'STYLE', label: 'Стиль' },
    { value: 'SECURITY', label: 'Безопасность' },
    { value: 'POLICY', label: 'Политика' },
];

const STATUS_OPTIONS = [
    { value: 'EXPERIMENTAL', label: 'Экспериментальный' },
    { value: 'STABLE', label: 'Стабильный' },
    { value: 'DRAFT', label: 'Черновик' },
    { value: 'DISABLED', label: 'Отключен' },
];

const SEVERITY_OPTIONS = [
    { value: 'LOW', label: 'Низкая' },
    { value: 'MEDIUM', label: 'Средняя' },
    { value: 'HIGH', label: 'Высокая' },
    { value: 'CRITICAL', label: 'Критическая' },
];

const SOURCE_TYPE_OPTIONS = [
    { value: 'PAGE', label: 'Страница' },
    { value: 'FILE', label: 'Файл' },
];

const FRAGMENT_TYPE_OPTIONS = [
    { value: 'DATA_CONTRACT', label: 'Контракт данных' },
    { value: 'API_CONTRACT', label: 'API-контракт' },
    { value: 'BUSINESS_RULE', label: 'Бизнес-правило' },
    { value: 'REQUIREMENT', label: 'Требование' },
    { value: 'REFERENCE', label: 'Справка' },
    { value: 'OPEN_QUESTION', label: 'Открытый вопрос' },
];

const RUN_STATUS_LABELS: Record<string, string> = {
    QUEUED: 'В очереди',
    RUNNING: 'Выполняется',
    PREVIEW_READY: 'Предпросмотр готов',
    NEEDS_REVIEW: 'Ожидает ревью',
    APPROVED: 'Согласован',
    PUBLISHED: 'Опубликован',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменен',
};

const formatRunDate = (value?: string | null) => (
    value ? new Date(value).toLocaleString('ru-RU', {
        day: '2-digit',
        month: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
    }) : 'нет данных'
);

const normalizeCatalogValue = (value: unknown) => String(value ?? '').toLocaleLowerCase('ru-RU');

const matchesCatalogSearch = (query: string, values: unknown[]) => {
    if (!query) {
        return true;
    }
    return values.some(value => normalizeCatalogValue(value).includes(query));
};

const templateSkillCount = (template: ArtifactAgentTemplate) => (
    Array.isArray(template.skillKeys) ? template.skillKeys.length : 0
);

const templateValidatorCount = (template: ArtifactAgentTemplate) => (
    Array.isArray(template.validatorKeys) ? template.validatorKeys.length : 0
);

const templateHasIssue = (template: ArtifactAgentTemplate) => (
    template.enabled === false || templateSkillCount(template) === 0 || templateValidatorCount(template) === 0
);

const optionLabel = (options: Array<{ value: string; label: string }>, value?: string | null) => (
    options.find(option => option.value === value)?.label ?? value ?? 'не задано'
);

const runSourcePage = (run: ArtifactAgentRun): { id: string; title: string } | null => {
    const refs = Array.isArray(run.sourceRefs) ? run.sourceRefs : [];
    const pageRef = refs.find(ref => ref?.type === 'PAGE' && ref?.id);
    if (!pageRef) {
        return null;
    }
    return {
        id: String(pageRef.id),
        title: String(pageRef.title || pageRef.id),
    };
};

const isRecord = (value: unknown): value is Record<string, any> => (
    Boolean(value) && !Array.isArray(value) && typeof value === 'object'
);

const schemaProperties = (schema?: Record<string, any> | null): Record<string, any> => (
    isRecord(schema?.properties) ? schema.properties : {}
);

const hasSchemaProperties = (schema?: Record<string, any> | null) => (
    Object.keys(schemaProperties(schema)).length > 0
);

const cloneSchemaValue = (value: unknown): any => {
    if (Array.isArray(value)) {
        return value.map(cloneSchemaValue);
    }
    if (isRecord(value)) {
        return Object.fromEntries(Object.entries(value).map(([key, nestedValue]) => [key, cloneSchemaValue(nestedValue)]));
    }
    return value;
};

const requiredNames = (value: unknown): string[] => (
    Array.isArray(value)
        ? value.map(item => String(item ?? '').trim()).filter(Boolean)
        : []
);

const mergeRequired = (current: unknown, addition: unknown): string[] => (
    Array.from(new Set([...requiredNames(current), ...requiredNames(addition)]))
);

const mergeJsonSchema = (target: Record<string, any>, addition: Record<string, any>) => {
    Object.entries(addition).forEach(([key, value]) => {
        if (key === 'properties') {
            const currentProperties = isRecord(target.properties) ? { ...target.properties } : {};
            Object.entries(isRecord(value) ? value : {}).forEach(([propertyName, propertySchema]) => {
                if (isRecord(currentProperties[propertyName]) && isRecord(propertySchema)) {
                    const mergedProperty = { ...currentProperties[propertyName] };
                    mergeJsonSchema(mergedProperty, propertySchema);
                    currentProperties[propertyName] = mergedProperty;
                } else {
                    currentProperties[propertyName] = cloneSchemaValue(propertySchema);
                }
            });
            target.properties = currentProperties;
            return;
        }
        if (key === 'required') {
            target.required = mergeRequired(target.required, value);
            return;
        }
        if (key !== '$schema' && key !== '$id') {
            target[key] = cloneSchemaValue(value);
        }
    });
};

const outputContractSchema = (skill: ArtifactAgentSkill): Record<string, any> | null => {
    const outputContract = skill.outputContract;
    if (!isRecord(outputContract)) {
        return null;
    }
    for (const key of ['payloadSchema', 'artifactSchema', 'jsonSchema', 'schema', 'payload']) {
        if (isRecord(outputContract[key])) {
            return outputContract[key];
        }
    }
    if (isRecord(outputContract.properties) || Array.isArray(outputContract.required) || outputContract.type === 'object') {
        return outputContract;
    }
    return null;
};

const normalizeStrictSchema = (schema: Record<string, any>): Record<string, any> => {
    const normalized = cloneSchemaValue(schema) as Record<string, any>;
    ['allOf', 'not', 'dependentRequired', 'dependentSchemas', 'if', 'then', 'else', '$schema', '$id'].forEach(key => {
        delete normalized[key];
    });
    if (isRecord(normalized.items)) {
        normalized.items = normalizeStrictSchema(normalized.items);
    } else if (Array.isArray(normalized.items)) {
        normalized.items = normalized.items.map(item => isRecord(item) ? normalizeStrictSchema(item) : item);
    }
    if (Array.isArray(normalized.anyOf)) {
        normalized.anyOf = normalized.anyOf.map(item => isRecord(item) ? normalizeStrictSchema(item) : item);
    }
    if (isRecord(normalized.properties)) {
        normalized.properties = Object.fromEntries(
            Object.entries(normalized.properties).map(([key, value]) => [key, isRecord(value) ? normalizeStrictSchema(value) : value]),
        );
        normalized.type = normalized.type ?? 'object';
    }
    const isObjectSchema = normalized.type === 'object'
        || (Array.isArray(normalized.type) && normalized.type.includes('object'))
        || isRecord(normalized.properties);
    if (isObjectSchema) {
        const properties = isRecord(normalized.properties) ? normalized.properties : {};
        normalized.properties = properties;
        normalized.required = Object.keys(properties);
        normalized.additionalProperties = false;
    }
    return normalized;
};

const citationSchema = (): Record<string, any> => ({
    type: 'array',
    items: {
        type: 'object',
        properties: {
            fieldPath: { type: 'string' },
            sourceFragmentId: { type: 'string' },
            confidence: { type: 'number', minimum: 0, maximum: 1 },
        },
        required: ['fieldPath', 'sourceFragmentId', 'confidence'],
        additionalProperties: false,
    },
});

const buildResponseSchemaPreview = (
    contract: ArtifactAgentContract | null,
    selectedSkills: ArtifactAgentSkill[],
): Record<string, any> | null => {
    if (!hasSchemaProperties(contract?.jsonSchema)) {
        return null;
    }
    const payloadSchema = cloneSchemaValue(contract?.jsonSchema ?? {}) as Record<string, any>;
    selectedSkills.forEach(skill => {
        const skillSchema = outputContractSchema(skill);
        if (skillSchema) {
            mergeJsonSchema(payloadSchema, skillSchema);
        }
    });
    return normalizeStrictSchema({
        type: 'object',
        properties: {
            payload: normalizeStrictSchema(payloadSchema),
            markdown: { type: 'string' },
            citations: citationSchema(),
        },
        required: ['payload', 'markdown', 'citations'],
        additionalProperties: false,
    });
};

const validationModeFor = (validator: ArtifactAgentValidator): string => {
    if (typeof validator.gateProfile?.validationMode === 'string' && validator.gateProfile.validationMode.trim()) {
        return validator.gateProfile.validationMode.trim();
    }
    const configuredMode = isRecord(validator.ruleConfig) ? validator.ruleConfig.validationMode : null;
    if (typeof configuredMode === 'string' && configuredMode.trim()) {
        return configuredMode.trim();
    }
    const key = validator.key.toLocaleLowerCase('ru-RU');
    if (key.includes('publish-policy')) {
        return 'PUBLISH_GATE';
    }
    if (key.includes('manual') || key.includes('review') || key.includes('open-question')) {
        return 'REVIEW_GATE';
    }
    return 'DRAFT_PREVIEW';
};

const gateModeFor = (validator: ArtifactAgentValidator): string => {
    if (typeof validator.gateProfile?.gateMode === 'string' && validator.gateProfile.gateMode.trim()) {
        return validator.gateProfile.gateMode.trim();
    }
    return validator.blocking ? 'BLOCKING' : 'ADVISORY';
};

const runProvider = (run: ArtifactAgentRun): string => {
    const llm = isRecord(run.requestOptions?.llm) ? run.requestOptions.llm : {};
    return String(llm.provider ?? run.requestOptions?.llmProvider ?? run.requestOptions?.provider ?? 'auto');
};

const runModel = (run: ArtifactAgentRun): string => {
    const llm = isRecord(run.requestOptions?.llm) ? run.requestOptions.llm : {};
    return String(llm.model ?? llm.modelName ?? run.requestOptions?.llmModel ?? run.requestOptions?.model ?? 'auto');
};

const runSchemaMode = (run: ArtifactAgentRun): string => (
    hasSchemaProperties(run.contractSnapshot?.jsonSchema) ? 'json_schema strict' : 'json_object'
);

export const KnowledgeArtifactAgentsPage: FC = () => {
    const { navigate } = useRouter();
    const [templates, setTemplates] = useState<ArtifactAgentTemplate[]>([]);
    const [skills, setSkills] = useState<ArtifactAgentSkill[]>([]);
    const [skillVersions, setSkillVersions] = useState<ArtifactAgentSkillVersion[]>([]);
    const [skillVersionReport, setSkillVersionReport] = useState<ArtifactAgentSkillVersionChangeReport | null>(null);
    const [skillReportFromVersion, setSkillReportFromVersion] = useState('');
    const [skillReportToVersion, setSkillReportToVersion] = useState('');
    const [validators, setValidators] = useState<ArtifactAgentValidator[]>([]);
    const [contracts, setContracts] = useState<ArtifactAgentContract[]>([]);
    const [featureFlags, setFeatureFlags] = useState<ArtifactAgentFeatureFlag[]>([]);
    const [readinessReport, setReadinessReport] = useState<ArtifactAgentReadinessReport | null>(null);
    const [templateForm, setTemplateForm] = useState<TemplateForm>(emptyTemplateForm());
    const [skillForm, setSkillForm] = useState<SkillForm>(emptySkillForm());
    const [validatorForm, setValidatorForm] = useState<ValidatorForm>(emptyValidatorForm());
    const [activeWorkspace, setActiveWorkspace] = useState<ActiveWorkspace>(getInitialWorkspace);
    const [activePageTab, setActivePageTab] = useState<PageTab>(getInitialPageTab);
    const [isLoading, setIsLoading] = useState(false);
    const [isReadinessLoading, setIsReadinessLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [isVersionsLoading, setIsVersionsLoading] = useState(false);
    const [isSkillReportLoading, setIsSkillReportLoading] = useState(false);
    const [runHistory, setRunHistory] = useState<ArtifactAgentRun[]>([]);
    const [historyTemplateId, setHistoryTemplateId] = useState('');
    const [isRunHistoryLoading, setIsRunHistoryLoading] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [jsonErrors, setJsonErrors] = useState<Partial<Record<JsonFieldKey, string>>>({});
    const [catalogSearch, setCatalogSearch] = useState('');
    const [templateFilter, setTemplateFilter] = useState<TemplateFilter>('all');

    const handlePageTabChange = useCallback((tab: PageTab) => {
        setActivePageTab(tab);
        const workspace = workspaceForPageTab(tab);
        if (workspace) {
            setActiveWorkspace(workspace);
        }
        replacePageTabInUrl(tab);
    }, []);

    useEffect(() => {
        if (typeof window === 'undefined') {
            return undefined;
        }

        const syncPageTabFromLocation = () => {
            const params = new URLSearchParams(window.location.search);
            const rawTab = params.get('tab');
            const nextTab = pageTabFromValue(rawTab);
            setActivePageTab(nextTab);
            const workspace = workspaceForPageTab(nextTab);
            if (workspace) {
                setActiveWorkspace(workspace);
            }
            if (rawTab !== nextTab) {
                replacePageTabInUrl(nextTab);
            }
        };

        syncPageTabFromLocation();
        window.addEventListener('popstate', syncPageTabFromLocation);
        return () => window.removeEventListener('popstate', syncPageTabFromLocation);
    }, []);

    const loadCatalog = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const [loadedTemplates, loadedSkills, loadedValidators, loadedContracts, loadedFeatureFlags] = await Promise.all([
                knowledgeApi.getArtifactAgentTemplates(),
                knowledgeApi.getArtifactAgentSkills(),
                knowledgeApi.getArtifactAgentValidators(),
                knowledgeApi.getArtifactAgentContracts(),
                knowledgeApi.getArtifactAgentFeatureFlags(),
            ]);
            setTemplates(loadedTemplates);
            setSkills(loadedSkills);
            setValidators(loadedValidators);
            setContracts(loadedContracts);
            setFeatureFlags(loadedFeatureFlags);
            setActiveWorkspace(current => {
                if (current === 'skill' && loadedSkills.length === 0) {
                    return 'template';
                }
                if (current === 'validator' && loadedValidators.length === 0) {
                    return loadedSkills.length > 0 ? 'skill' : 'template';
                }
                if (current === 'template' && loadedTemplates.length === 0 && loadedSkills.length > 0) {
                    return 'skill';
                }
                if (current === 'template' && loadedTemplates.length === 0 && loadedSkills.length === 0 && loadedValidators.length > 0) {
                    return 'validator';
                }
                return current;
            });
            if (loadedTemplates.length > 0) {
                setTemplateForm(templateToForm(loadedTemplates[0], loadedSkills, loadedValidators));
            }
            if (loadedSkills.length > 0) {
                setSkillForm(skillToForm(loadedSkills[0]));
            }
            if (loadedValidators.length > 0) {
                setValidatorForm(validatorToForm(loadedValidators[0]));
            }
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось загрузить каталог артефактных агентов';
            setError(message);
            toast.error(message);
        } finally {
            setIsLoading(false);
        }
    }, []);

    const loadReadinessReport = useCallback(async () => {
        setIsReadinessLoading(true);
        try {
            const report = await knowledgeApi.getArtifactAgentReadinessReport();
            setReadinessReport(report);
        } catch (reason) {
            if (errorStatus(reason) === 404) {
                setReadinessReport(null);
                return;
            }
            const message = reason instanceof Error ? reason.message : 'Failed to load artifact readiness report';
            setError(message);
            toast.error(message);
        } finally {
            setIsReadinessLoading(false);
        }
    }, []);

    const loadRunHistory = useCallback(async () => {
        setIsRunHistoryLoading(true);
        try {
            const runs = await knowledgeApi.getArtifactAgentRuns(historyTemplateId || undefined, 30);
            setRunHistory(runs);
        } catch (reason) {
            if (
                errorStatus(reason) === 404
                && reason instanceof Error
                && reason.message.includes('/knowledge/artifact-agent/runs')
            ) {
                setRunHistory([]);
                return;
            }
            const message = reason instanceof Error ? reason.message : 'Не удалось загрузить историю запусков';
            setError(message);
            toast.error(message);
        } finally {
            setIsRunHistoryLoading(false);
        }
    }, [historyTemplateId]);

    useEffect(() => {
        void loadCatalog();
    }, [loadCatalog]);

    useEffect(() => {
        void loadReadinessReport();
    }, [loadReadinessReport]);

    useEffect(() => {
        void loadRunHistory();
    }, [loadRunHistory]);

    const selectedTemplate = useMemo(
        () => templates.find(template => template.id === templateForm.id) ?? null,
        [templateForm.id, templates],
    );
    const selectedSkill = useMemo(
        () => skills.find(skill => skill.id === skillForm.id) ?? null,
        [skillForm.id, skills],
    );
    const selectedValidator = useMemo(
        () => validators.find(validator => validator.id === validatorForm.id) ?? null,
        [validatorForm.id, validators],
    );
    const inputPolicy = useMemo(() => safeParseObject(templateForm.inputPolicyText), [templateForm.inputPolicyText]);
    const selectedSourceTypes = useMemo(
        () => Array.isArray(inputPolicy.sourceTypes) ? inputPolicy.sourceTypes.map(String) : [],
        [inputPolicy],
    );
    const selectedFragmentTypes = useMemo(
        () => Array.isArray(inputPolicy.preferredFragmentTypes) ? inputPolicy.preferredFragmentTypes.map(String) : [],
        [inputPolicy],
    );
    const normalizedCatalogSearch = useMemo(
        () => catalogSearch.trim().toLocaleLowerCase('ru-RU'),
        [catalogSearch],
    );
    const activeTemplateCount = useMemo(
        () => templates.filter(template => template.enabled !== false).length,
        [templates],
    );
    const disabledTemplateCount = templates.length - activeTemplateCount;
    const issueTemplateCount = useMemo(
        () => templates.filter(templateHasIssue).length,
        [templates],
    );
    const stableSkillCount = useMemo(
        () => skills.filter(skill => skill.status === 'STABLE').length,
        [skills],
    );
    const blockingValidatorCount = useMemo(
        () => validators.filter(validator => Boolean(validator.blocking)).length,
        [validators],
    );
    const runningRunCount = useMemo(
        () => runHistory.filter(run => run.status === 'RUNNING' || run.status === 'QUEUED').length,
        [runHistory],
    );
    const failedRunCount = useMemo(
        () => runHistory.filter(run => run.status === 'FAILED').length,
        [runHistory],
    );
    const filteredTemplates = useMemo(
        () => templates.filter(template => {
            const filterMatch = templateFilter === 'all'
                || (templateFilter === 'issues' && templateHasIssue(template))
                || (templateFilter === 'disabled' && template.enabled === false);
            return filterMatch && matchesCatalogSearch(normalizedCatalogSearch, [
                template.name,
                template.key,
                template.artifactType,
                template.description,
            ]);
        }),
        [normalizedCatalogSearch, templateFilter, templates],
    );
    const filteredSkills = useMemo(
        () => skills.filter(skill => matchesCatalogSearch(normalizedCatalogSearch, [
            skill.name,
            skill.key,
            skill.skillType,
            skill.status,
            skill.description,
        ])),
        [normalizedCatalogSearch, skills],
    );
    const filteredValidators = useMemo(
        () => validators.filter(validator => matchesCatalogSearch(normalizedCatalogSearch, [
            validator.name,
            validator.key,
            validator.validatorType,
            validator.severity,
            validator.status,
            validator.description,
        ])),
        [normalizedCatalogSearch, validators],
    );
    const selectedTemplateContract = useMemo(
        () => contracts.find(contract => contract.id === templateForm.artifactContractId)
            ?? contracts.find(contract => contract.artifactType === templateForm.artifactType)
            ?? null,
        [contracts, templateForm.artifactContractId, templateForm.artifactType],
    );
    const selectedTemplateSkills = useMemo(
        () => skills.filter(skill => templateForm.skillKeys.includes(skill.key)),
        [skills, templateForm.skillKeys],
    );
    const selectedTemplateValidators = useMemo(
        () => validators.filter(validator => templateForm.validatorKeys.includes(validator.key)),
        [templateForm.validatorKeys, validators],
    );
    const responseSchemaPreview = useMemo(
        () => buildResponseSchemaPreview(selectedTemplateContract, selectedTemplateSkills),
        [selectedTemplateContract, selectedTemplateSkills],
    );
    const outputContractSchemaCount = useMemo(
        () => selectedTemplateSkills.filter(skill => outputContractSchema(skill)).length,
        [selectedTemplateSkills],
    );
    const blockingSelectedValidatorCount = useMemo(
        () => selectedTemplateValidators.filter(validator => Boolean(validator.blocking)).length,
        [selectedTemplateValidators],
    );
    const schemaPreviewText = useMemo(
        () => responseSchemaPreview ? JSON.stringify(responseSchemaPreview, null, 2) : '',
        [responseSchemaPreview],
    );
    const templateWarnings = useMemo(() => {
        const warnings: string[] = [];
        if (templateForm.enabled === false) {
            warnings.push('Шаблон отключен.');
        }
        if (selectedTemplateSkills.length === 0) {
            warnings.push('Не выбраны навыки.');
        }
        if (selectedTemplateValidators.length === 0) {
            warnings.push('Не выбраны проверки.');
        }
        if (selectedTemplateValidators.length > 0 && blockingSelectedValidatorCount === 0) {
            warnings.push('Нет блокирующей проверки.');
        }
        if (!selectedTemplateContract) {
            warnings.push('Контракт не найден.');
        } else if (!hasSchemaProperties(selectedTemplateContract.jsonSchema)) {
            warnings.push('В контракте нет JSON Schema.');
        }
        if (selectedTemplateSkills.length > 0 && outputContractSchemaCount === 0) {
            warnings.push('outputContract навыков не уточняет schema.');
        }
        if (selectedSourceTypes.length === 0) {
            warnings.push('Источник не выбран.');
        }
        return warnings;
    }, [
        blockingSelectedValidatorCount,
        outputContractSchemaCount,
        selectedSourceTypes.length,
        selectedTemplateContract,
        selectedTemplateSkills.length,
        selectedTemplateValidators.length,
        templateForm.enabled,
    ]);
    const readinessItems = useMemo(
        () => [
            { label: 'Контракт', ok: Boolean(selectedTemplateContract), detail: selectedTemplateContract ? selectedTemplateContract.schemaVersion : 'нет' },
            { label: 'Payload schema', ok: hasSchemaProperties(selectedTemplateContract?.jsonSchema), detail: `${Object.keys(schemaProperties(selectedTemplateContract?.jsonSchema)).length} полей` },
            { label: 'Strict response', ok: Boolean(responseSchemaPreview), detail: responseSchemaPreview ? 'json_schema' : 'нет schema' },
            { label: 'outputContract', ok: outputContractSchemaCount > 0, detail: `${outputContractSchemaCount}/${selectedTemplateSkills.length}` },
            { label: 'Quality gate', ok: selectedTemplateValidators.length > 0 && blockingSelectedValidatorCount > 0, detail: `${blockingSelectedValidatorCount} блок.` },
        ],
        [
            blockingSelectedValidatorCount,
            outputContractSchemaCount,
            responseSchemaPreview,
            selectedTemplateContract,
            selectedTemplateSkills.length,
            selectedTemplateValidators.length,
        ],
    );
    const assemblyStages = useMemo(
        () => [
            { label: 'Источник', value: selectedSourceTypes.length > 0 ? selectedSourceTypes.join(', ') : 'не задан', ok: selectedSourceTypes.length > 0 },
            { label: 'Декомпозиция', value: selectedFragmentTypes.length > 0 ? `${selectedFragmentTypes.length} типов` : 'по умолчанию', ok: true },
            { label: 'Навыки', value: `${selectedTemplateSkills.length}`, ok: selectedTemplateSkills.length > 0 },
            { label: 'Контракт', value: selectedTemplateContract ? `v${selectedTemplateContract.schemaVersion}` : 'нет', ok: Boolean(selectedTemplateContract) },
            { label: 'Генерация', value: responseSchemaPreview ? 'json_schema strict' : 'json_object', ok: Boolean(responseSchemaPreview) },
            { label: 'Проверки', value: `${selectedTemplateValidators.length}`, ok: selectedTemplateValidators.length > 0 },
            { label: 'Публикация', value: String(safeParseObject(templateForm.publishPolicyText).target ?? 'KNOWLEDGE_PAGE'), ok: true },
        ],
        [
            responseSchemaPreview,
            selectedFragmentTypes.length,
            selectedSourceTypes,
            selectedTemplateContract,
            selectedTemplateSkills.length,
            selectedTemplateValidators.length,
            templateForm.publishPolicyText,
        ],
    );
    const selectedTemplateIssueCount = useMemo(() => {
        if (activeWorkspace !== 'template') {
            return 0;
        }
        return [
            templateForm.enabled === false,
            selectedTemplateSkills.length === 0,
            selectedTemplateValidators.length === 0,
            !selectedTemplateContract,
            !hasSchemaProperties(selectedTemplateContract?.jsonSchema),
        ].filter(Boolean).length;
    }, [activeWorkspace, selectedTemplateContract, selectedTemplateSkills.length, selectedTemplateValidators.length, templateForm.enabled]);
    const selectedTemplateReadiness = useMemo(
        () => readinessReport?.templates.find(template =>
            template.templateId === templateForm.id || template.templateKey === templateForm.key,
        ) ?? null,
        [readinessReport, templateForm.id, templateForm.key],
    );
    const readinessDashboardStatus = useMemo(() => {
        if (!readinessReport) {
            return isReadinessLoading ? 'LOADING' : 'LOCAL';
        }
        if (readinessReport.summary.blockedTemplates > 0) {
            return 'BLOCKED';
        }
        if (readinessReport.summary.warningTemplates > 0) {
            return 'WARNING';
        }
        return 'READY';
    }, [isReadinessLoading, readinessReport]);
    const readinessDashboardItems = useMemo(() => {
        if (!readinessReport) {
            return [
                { label: 'Catalog', value: `${templates.length} templates`, ok: templates.length > 0 },
                { label: 'Local issues', value: String(issueTemplateCount), ok: issueTemplateCount === 0 },
                { label: 'Blocking checks', value: String(blockingValidatorCount), ok: blockingValidatorCount > 0 },
                { label: 'Strict preview', value: responseSchemaPreview ? 'json_schema' : 'selected template risk', ok: Boolean(responseSchemaPreview) },
            ];
        }
        const { summary } = readinessReport;
        const coverage = (missing: number) => summary.totalTemplates > 0
            ? `${summary.totalTemplates - missing}/${summary.totalTemplates}`
            : '0/0';
        return [
            { label: 'json_schema', value: `${summary.strictSchemaTemplates}/${summary.totalTemplates}`, ok: summary.missingContractSchemas === 0 },
            { label: 'Skill contracts', value: summary.missingSkillOutputContracts === 0 ? '0 missing' : `${summary.missingSkillOutputContracts} missing`, ok: summary.missingSkillOutputContracts === 0 },
            { label: 'Draft gates', value: coverage(summary.missingDraftGates), ok: summary.missingDraftGates === 0 },
            { label: 'Review gates', value: coverage(summary.missingReviewGates), ok: summary.missingReviewGates === 0 },
            { label: 'Publish gates', value: coverage(summary.missingPublishGates), ok: summary.missingPublishGates === 0 },
        ];
    }, [blockingValidatorCount, issueTemplateCount, readinessReport, responseSchemaPreview, templates.length]);
    const readinessAttentionTemplates = useMemo<ArtifactAgentTemplateReadiness[]>(
        () => (readinessReport?.templates ?? [])
            .filter(template => template.status !== 'READY')
            .sort((left, right) => {
                const leftRank = left.status === 'BLOCKED' ? 0 : 1;
                const rightRank = right.status === 'BLOCKED' ? 0 : 1;
                return leftRank - rightRank || left.score - right.score || left.templateName.localeCompare(right.templateName);
            })
            .slice(0, 5),
        [readinessReport],
    );
    const clearJsonError = useCallback((field: JsonFieldKey) => {
        setJsonErrors(current => {
            if (!current[field]) {
                return current;
            }
            const next = { ...current };
            delete next[field];
            return next;
        });
    }, []);

    const parseObjectField = useCallback((
        field: JsonFieldKey,
        label: string,
        value: string,
        errors: Partial<Record<JsonFieldKey, string>>,
    ): Record<string, any> | null => {
        try {
            return parseObject(value, label);
        } catch (reason) {
            errors[field] = reason instanceof SyntaxError
                ? `${label}: некорректный JSON.`
                : reason instanceof Error ? reason.message : `${label}: некорректный JSON.`;
            return null;
        }
    }, []);

    const parseArrayField = useCallback((
        field: JsonFieldKey,
        label: string,
        value: string,
        errors: Partial<Record<JsonFieldKey, string>>,
    ): any[] | null => {
        try {
            return parseArray(value, label);
        } catch (reason) {
            errors[field] = reason instanceof SyntaxError
                ? `${label}: некорректный JSON.`
                : reason instanceof Error ? reason.message : `${label}: некорректный JSON.`;
            return null;
        }
    }, []);

    const updateInputPolicyArray = useCallback((key: 'sourceTypes' | 'preferredFragmentTypes', value: string) => {
        setTemplateForm(current => {
            const policy = safeParseObject(current.inputPolicyText);
            const currentValues = Array.isArray(policy[key]) ? policy[key].map(String) : [];
            return {
                ...current,
                inputPolicyText: jsonText({
                    ...policy,
                    [key]: toggleKey(currentValues, value),
                }),
            };
        });
        clearJsonError('template.inputPolicy');
    }, [clearJsonError]);

    const applySkillVersion = useCallback((version: ArtifactAgentSkillVersion) => {
        setSkillForm(current => ({
            ...current,
            version: version.version,
            instruction: version.instruction ?? '',
            examplesText: jsonText(version.examples ?? [], '[]'),
            testsText: jsonText(version.tests ?? [], '[]'),
            changelog: version.changelog ?? '',
            status: version.status ?? current.status,
        }));
        setJsonErrors(current => {
            const next = { ...current };
            delete next['skill.examples'];
            delete next['skill.tests'];
            return next;
        });
    }, []);

    useEffect(() => {
        if (!skillForm.id) {
            setSkillVersions([]);
            setSkillVersionReport(null);
            setSkillReportFromVersion('');
            setSkillReportToVersion('');
            return;
        }
        let active = true;
        setIsVersionsLoading(true);
        setSkillVersionReport(null);
        knowledgeApi.getArtifactAgentSkillVersions(skillForm.id)
            .then(versions => {
                if (active) {
                    setSkillVersions(versions);
                    setSkillReportFromVersion(versions[1]?.version ?? versions[0]?.version ?? '');
                    setSkillReportToVersion(versions[0]?.version ?? '');
                }
            })
            .catch(reason => {
                const message = reason instanceof Error ? reason.message : 'Не удалось загрузить версии навыка';
                if (active) {
                    setSkillVersions([]);
                    setSkillVersionReport(null);
                    setSkillReportFromVersion('');
                    setSkillReportToVersion('');
                    toast.error(message);
                }
            })
            .finally(() => {
                if (active) {
                    setIsVersionsLoading(false);
                }
            });
        return () => {
            active = false;
        };
    }, [skillForm.id]);

    const loadSkillVersionReport = useCallback(async () => {
        if (!skillForm.id || !skillReportFromVersion || !skillReportToVersion) {
            return;
        }
        setIsSkillReportLoading(true);
        setError(null);
        try {
            const report = await knowledgeApi.getArtifactAgentSkillVersionReport(
                skillForm.id,
                skillReportFromVersion,
                skillReportToVersion,
            );
            setSkillVersionReport(report);
            toast.success('Отчет по версиям навыка построен');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось построить отчет по версиям навыка';
            setError(message);
            toast.error(message);
        } finally {
            setIsSkillReportLoading(false);
        }
    }, [skillForm.id, skillReportFromVersion, skillReportToVersion]);

    const saveTemplate = useCallback(async () => {
        setIsSaving(true);
        setError(null);
        try {
            const nextJsonErrors: Partial<Record<JsonFieldKey, string>> = {};
            const inputPolicyValue = parseObjectField('template.inputPolicy', 'Политика входных данных', templateForm.inputPolicyText, nextJsonErrors);
            const reviewPolicyValue = parseObjectField('template.reviewPolicy', 'Политика ревью', templateForm.reviewPolicyText, nextJsonErrors);
            const publishPolicyValue = parseObjectField('template.publishPolicy', 'Политика публикации', templateForm.publishPolicyText, nextJsonErrors);
            setJsonErrors(nextJsonErrors);
            if (!inputPolicyValue || !reviewPolicyValue || !publishPolicyValue) {
                throw new Error('Исправьте JSON-поля шаблона.');
            }
            const request: UpsertArtifactAgentTemplateRequest = {
                key: templateForm.key,
                name: templateForm.name,
                description: templateForm.description,
                artifactType: templateForm.artifactType,
                artifactContractId: templateForm.artifactContractId || null,
                inputPolicy: inputPolicyValue,
                reviewPolicy: reviewPolicyValue,
                publishPolicy: publishPolicyValue,
                skillKeys: templateForm.skillKeys,
                validatorKeys: templateForm.validatorKeys,
                enabled: templateForm.enabled,
                scopeType: 'GLOBAL',
            };
            const saved = templateForm.id
                ? await knowledgeApi.updateArtifactAgentTemplate(templateForm.id, request)
                : await knowledgeApi.createArtifactAgentTemplate(request);
            toast.success('Шаблон сохранен');
            await Promise.all([loadCatalog(), loadReadinessReport()]);
            setTemplateForm(current => ({ ...current, id: saved.id }));
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось сохранить шаблон';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [loadCatalog, loadReadinessReport, parseObjectField, templateForm]);

    const saveSkill = useCallback(async () => {
        setIsSaving(true);
        setError(null);
        try {
            if (!skillForm.instruction.trim()) {
                throw new Error('Инструкция версии навыка обязательна.');
            }
            const nextJsonErrors: Partial<Record<JsonFieldKey, string>> = {};
            const inputContractValue = parseObjectField('skill.inputContract', 'Входной контракт', skillForm.inputContractText, nextJsonErrors);
            const outputContractValue = parseObjectField('skill.outputContract', 'Выходной контракт', skillForm.outputContractText, nextJsonErrors);
            const examplesValue = parseArrayField('skill.examples', 'Примеры', skillForm.examplesText, nextJsonErrors);
            const testsValue = parseArrayField('skill.tests', 'Тесты', skillForm.testsText, nextJsonErrors);
            setJsonErrors(nextJsonErrors);
            if (!inputContractValue || !outputContractValue || !examplesValue || !testsValue) {
                throw new Error('Исправьте JSON-поля навыка.');
            }
            const request: UpsertArtifactAgentSkillRequest = {
                key: skillForm.key,
                name: skillForm.name,
                description: skillForm.description,
                skillType: skillForm.skillType,
                status: skillForm.status,
                version: skillForm.version,
                instruction: skillForm.instruction || null,
                inputContract: inputContractValue,
                outputContract: outputContractValue,
                examples: examplesValue,
                tests: testsValue,
                changelog: skillForm.changelog || null,
                scopeType: 'GLOBAL',
            };
            const saved = skillForm.id
                ? await knowledgeApi.updateArtifactAgentSkill(skillForm.id, request)
                : await knowledgeApi.createArtifactAgentSkill(request);
            toast.success('Навык сохранен');
            await Promise.all([loadCatalog(), loadReadinessReport()]);
            setSkillForm(current => ({ ...current, id: saved.id }));
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось сохранить навык';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [loadCatalog, loadReadinessReport, parseArrayField, parseObjectField, skillForm]);

    const saveValidator = useCallback(async () => {
        setIsSaving(true);
        setError(null);
        try {
            const nextJsonErrors: Partial<Record<JsonFieldKey, string>> = {};
            const ruleConfigValue = parseObjectField('validator.ruleConfig', 'Конфигурация правила', validatorForm.ruleConfigText, nextJsonErrors);
            const inputContractValue = parseObjectField('validator.inputContract', 'Входной контракт', validatorForm.inputContractText, nextJsonErrors);
            setJsonErrors(nextJsonErrors);
            if (!ruleConfigValue || !inputContractValue) {
                throw new Error('Исправьте JSON-поля проверки.');
            }
            const request: UpsertArtifactAgentValidatorRequest = {
                key: validatorForm.key,
                name: validatorForm.name,
                description: validatorForm.description,
                validatorType: validatorForm.validatorType,
                severity: validatorForm.severity,
                blocking: validatorForm.blocking,
                ruleConfig: ruleConfigValue,
                inputContract: inputContractValue,
                status: validatorForm.status,
                scopeType: 'GLOBAL',
            };
            const saved = validatorForm.id
                ? await knowledgeApi.updateArtifactAgentValidator(validatorForm.id, request)
                : await knowledgeApi.createArtifactAgentValidator(request);
            toast.success('Проверка сохранена');
            await Promise.all([loadCatalog(), loadReadinessReport()]);
            setValidatorForm(current => ({ ...current, id: saved.id }));
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось сохранить проверку';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [loadCatalog, loadReadinessReport, parseObjectField, validatorForm]);

    const disableSelectedSkill = useCallback(async () => {
        if (!skillForm.id) {
            return;
        }
        await knowledgeApi.disableArtifactAgentSkill(skillForm.id);
        toast.success('Навык отключен');
        setSkillForm(emptySkillForm());
        await Promise.all([loadCatalog(), loadReadinessReport()]);
    }, [loadCatalog, loadReadinessReport, skillForm.id]);

    const disableSelectedValidator = useCallback(async () => {
        if (!validatorForm.id) {
            return;
        }
        await knowledgeApi.disableArtifactAgentValidator(validatorForm.id);
        toast.success('Проверка отключена');
        setValidatorForm(emptyValidatorForm());
        await Promise.all([loadCatalog(), loadReadinessReport()]);
    }, [loadCatalog, loadReadinessReport, validatorForm.id]);

    const toggleFeatureFlag = useCallback(async (flag: ArtifactAgentFeatureFlag) => {
        await knowledgeApi.updateArtifactAgentFeatureFlag(flag.key, {
            enabled: !flag.enabled,
            metadata: flag.metadata ?? {},
        });
        toast.success('Флаг обновлен');
        await Promise.all([loadCatalog(), loadReadinessReport()]);
    }, [loadCatalog, loadReadinessReport]);

    return (
        <div className={styles.page}>
            <header className={styles.header}>
                <Button variant="secondary" icon={<ArrowLeft size={16} />} onClick={() => navigate('/knowledge')}>
                    База знаний
                </Button>
                <div className={styles.headerTitle}>
                    <Bot size={20} />
                    <div>
                        <h1>Артефактные агенты</h1>
                        <span>{templates.length} шаблонов / {skills.length} навыков / {validators.length} проверок</span>
                    </div>
                </div>
                <nav className={styles.headerTabs} role="tablist" aria-label="Разделы артефактных агентов">
                    <button
                        type="button"
                        role="tab"
                        aria-selected={activePageTab === 'templates'}
                        className={activePageTab === 'templates' ? styles.headerTabActive : styles.headerTab}
                        onClick={() => handlePageTabChange('templates')}
                    >
                        <ListFilter size={14} />
                        <span>Шаблоны</span>
                    </button>
                    <button
                        type="button"
                        role="tab"
                        aria-selected={activePageTab === 'skills'}
                        className={activePageTab === 'skills' ? styles.headerTabActive : styles.headerTab}
                        onClick={() => handlePageTabChange('skills')}
                    >
                        <Wrench size={14} />
                        <span>Навыки</span>
                    </button>
                    <button
                        type="button"
                        role="tab"
                        aria-selected={activePageTab === 'validators'}
                        className={activePageTab === 'validators' ? styles.headerTabActive : styles.headerTab}
                        onClick={() => handlePageTabChange('validators')}
                    >
                        <ShieldCheck size={14} />
                        <span>Проверки</span>
                    </button>
                    <button
                        type="button"
                        role="tab"
                        aria-selected={activePageTab === 'statistics'}
                        className={activePageTab === 'statistics' ? styles.headerTabActive : styles.headerTab}
                        onClick={() => handlePageTabChange('statistics')}
                    >
                        <BarChart3 size={14} />
                        <span>Статистика</span>
                    </button>
                    <button
                        type="button"
                        role="tab"
                        aria-selected={activePageTab === 'history'}
                        className={activePageTab === 'history' ? styles.headerTabActive : styles.headerTab}
                        onClick={() => handlePageTabChange('history')}
                    >
                        <History size={14} />
                        <span>История запусков</span>
                    </button>
                </nav>
                <Button
                    variant="secondary"
                    icon={isLoading || isReadinessLoading || isRunHistoryLoading ? <Loader2 size={16} className={styles.spinner} /> : <Sparkles size={16} />}
                    onClick={() => {
                        void loadCatalog();
                        void loadReadinessReport();
                        void loadRunHistory();
                    }}
                    disabled={isLoading || isReadinessLoading || isRunHistoryLoading}
                >
                    Обновить
                </Button>
            </header>

            {error && <div className={styles.errorBanner}>{error}</div>}

            {activePageTab === 'statistics' ? (
                <main className={styles.statisticsLayout}>
                    <section className={styles.insightsBar} aria-label="Сводка каталога артефактных агентов">
                        <article className={styles.insightItem}>
                            <CheckCircle2 size={16} />
                            <div>
                                <span>Активные шаблоны</span>
                                <strong>{activeTemplateCount}/{templates.length}</strong>
                            </div>
                        </article>
                        <article className={issueTemplateCount > 0 ? styles.insightItemWarning : styles.insightItem}>
                            <AlertTriangle size={16} />
                            <div>
                                <span>Требуют внимания</span>
                                <strong>{issueTemplateCount}</strong>
                            </div>
                        </article>
                        <article className={styles.insightItem}>
                            <Wrench size={16} />
                            <div>
                                <span>Стабильные навыки</span>
                                <strong>{stableSkillCount}/{skills.length}</strong>
                            </div>
                        </article>
                        <article className={styles.insightItem}>
                            <ShieldCheck size={16} />
                            <div>
                                <span>Блокирующие проверки</span>
                                <strong>{blockingValidatorCount}</strong>
                            </div>
                        </article>
                        <article className={failedRunCount > 0 ? styles.insightItemWarning : styles.insightItem}>
                            <History size={16} />
                            <div>
                                <span>Последние запуски</span>
                                <strong>{runningRunCount} активн. / {failedRunCount} ошибок</strong>
                            </div>
                        </article>
                    </section>

                    <section className={styles.safetyDashboard} aria-label="Artifact agent safety readiness">
                        <div className={styles.safetyDashboardHeader}>
                            <div>
                                <ShieldCheck size={16} />
                                <strong>Safety/readiness</strong>
                                <span>
                                    {readinessReport
                                        ? `${readinessReport.summary.readyTemplates} ready / ${readinessReport.summary.blockedTemplates} blocked`
                                        : isReadinessLoading ? 'Loading server report' : 'Local fallback'}
                                </span>
                            </div>
                            <strong className={`${styles.safetyStatus} ${
                                readinessDashboardStatus === 'BLOCKED'
                                    ? styles.safetyStatusBlocked
                                    : readinessDashboardStatus === 'WARNING'
                                        ? styles.safetyStatusWarning
                                        : readinessDashboardStatus === 'READY'
                                            ? styles.safetyStatusReady
                                            : styles.safetyStatusLocal
                            }`}>
                                {readinessDashboardStatus}
                            </strong>
                        </div>
                        <div className={styles.safetyDashboardGrid}>
                            {readinessDashboardItems.map(item => (
                                <article key={item.label} className={item.ok ? styles.safetyMetricOk : styles.safetyMetricWarn}>
                                    {item.ok ? <CheckCircle2 size={15} /> : <AlertTriangle size={15} />}
                                    <div>
                                        <span>{item.label}</span>
                                        <strong>{item.value}</strong>
                                    </div>
                                </article>
                            ))}
                        </div>
                        {selectedTemplateReadiness && (
                            <div className={styles.selectedReadinessStrip}>
                                <span>Selected template</span>
                                <strong>{selectedTemplateReadiness.status} / {selectedTemplateReadiness.score}</strong>
                                <small>
                                    draft {selectedTemplateReadiness.draftGateCount}
                                    {' / '}
                                    review {selectedTemplateReadiness.reviewGateCount}
                                    {' / '}
                                    publish {selectedTemplateReadiness.publishGateCount}
                                </small>
                            </div>
                        )}
                        {readinessAttentionTemplates.length > 0 && (
                            <div className={styles.readinessAttentionList}>
                                {readinessAttentionTemplates.map(template => (
                                    <article key={template.templateId}>
                                        <strong>{template.templateName}</strong>
                                        <span>{template.status} / {template.score}</span>
                                        <small>{template.issues[0] ?? template.warnings[0] ?? template.responseFormat}</small>
                                    </article>
                                ))}
                            </div>
                        )}
                    </section>
                </main>
            ) : activePageTab === 'history' ? (
                <main className={styles.historyLayout}>
                    <section className={`${styles.runHistoryBox} ${styles.runHistoryStandalone}`}>
                        <div className={styles.paneHeader}>
                            <h2>
                                <History size={15} />
                                История запусков
                            </h2>
                            <button
                                type="button"
                                className={styles.iconButton}
                                onClick={() => void loadRunHistory()}
                                aria-label="Обновить историю запусков"
                                disabled={isRunHistoryLoading}
                            >
                                {isRunHistoryLoading ? <Loader2 size={15} className={styles.spinner} /> : <RefreshCcw size={15} />}
                            </button>
                        </div>
                        <label className={styles.field}>
                            Шаблон
                            <select
                                value={historyTemplateId}
                                onChange={event => setHistoryTemplateId(event.target.value)}
                                disabled={isRunHistoryLoading}
                            >
                                <option value="">Все шаблоны</option>
                                {templates.map(template => (
                                    <option key={template.id} value={template.id}>{template.name}</option>
                                ))}
                            </select>
                        </label>
                        <div className={styles.runHistoryList}>
                            {isRunHistoryLoading ? (
                                <div className={styles.emptyState}>Загружаем историю запусков...</div>
                            ) : runHistory.length === 0 ? (
                                <div className={styles.emptyState}>Запусков пока нет.</div>
                            ) : runHistory.map(run => {
                                const sourcePage = runSourcePage(run);
                                const skillSnapshotCount = Array.isArray(run.skillSnapshot) ? run.skillSnapshot.length : 0;
                                const validatorSnapshotCount = Array.isArray(run.validatorSnapshot) ? run.validatorSnapshot.length : 0;
                                const contractVersion = String(run.contractSnapshot?.schemaVersion ?? 'n/a');
                                const statusClass = run.status === 'FAILED'
                                    ? styles.runStatusFailed
                                    : run.status === 'RUNNING' || run.status === 'QUEUED'
                                        ? styles.runStatusActive
                                        : run.status === 'CANCELLED'
                                            ? styles.runStatusMuted
                                            : styles.runStatusDone;
                                return (
                                    <article key={run.id} className={styles.runHistoryItem}>
                                        <div className={styles.runHistoryItemHeader}>
                                            <span className={`${styles.runStatusBadge} ${statusClass}`}>
                                                {RUN_STATUS_LABELS[run.status] ?? run.status}
                                            </span>
                                            <small>{formatRunDate(run.createdAt)}</small>
                                        </div>
                                        <strong>{run.artifactType}</strong>
                                        <code>{run.id}</code>
                                        {sourcePage && <span className={styles.runSourceTitle}>{sourcePage.title}</span>}
                                        {run.errorMessage && <p>{run.errorMessage}</p>}
                                        <div className={styles.runHistoryMeta}>
                                            {run.requestedBy && <span>{run.requestedBy}</span>}
                                            {run.qualityStatus && <span>Quality: {run.qualityStatus}{run.qualityScore != null ? ` ${Math.round(run.qualityScore * 100)}%` : ''}</span>}
                                        </div>
                                        <div className={styles.runSignalGrid}>
                                            <span>Provider <strong>{runProvider(run)}</strong></span>
                                            <span>Model <strong>{runModel(run)}</strong></span>
                                            <span>Mode <strong>{runSchemaMode(run)}</strong></span>
                                            <span>Contract <strong>{contractVersion}</strong></span>
                                            <span>Skills <strong>{skillSnapshotCount}</strong></span>
                                            <span>Checks <strong>{validatorSnapshotCount}</strong></span>
                                        </div>
                                        <Button
                                            variant="secondary"
                                            size="small"
                                            icon={<ExternalLink size={14} />}
                                            onClick={() => sourcePage && navigate(`/knowledge/${sourcePage.id}`)}
                                            disabled={!sourcePage}
                                        >
                                            Открыть источник
                                        </Button>
                                    </article>
                                );
                            })}
                        </div>
                    </section>
                </main>
            ) : (
            <main className={styles.layout}>
                <aside className={styles.listPane}>
                    <section className={styles.catalogSearchPanel}>
                        <label className={styles.searchField}>
                            <Search size={15} />
                            <input
                                aria-label="Поиск по каталогу"
                                value={catalogSearch}
                                onChange={event => setCatalogSearch(event.target.value)}
                                placeholder="Поиск по названию, ключу или типу"
                            />
                        </label>
                        {activePageTab === 'templates' && (
                            <div className={styles.filterRow} aria-label="Фильтр шаблонов">
                                {[
                                    { value: 'all' as const, label: 'Все', count: templates.length },
                                    { value: 'issues' as const, label: 'Внимание', count: issueTemplateCount },
                                    { value: 'disabled' as const, label: 'Откл.', count: disabledTemplateCount },
                                ].map(option => (
                                    <button
                                        key={option.value}
                                        type="button"
                                        className={templateFilter === option.value ? styles.filterChipActive : styles.filterChip}
                                        onClick={() => setTemplateFilter(option.value)}
                                    >
                                        <ListFilter size={12} />
                                        <span>{option.label}</span>
                                        <strong>{option.count}</strong>
                                    </button>
                                ))}
                            </div>
                        )}
                    </section>

                    {activePageTab === 'templates' && (
                    <section className={styles.sidebarSection}>
                        <div className={styles.paneHeader}>
                            <h2>Шаблоны <span>{filteredTemplates.length}/{templates.length}</span></h2>
                            <button
                                type="button"
                                className={styles.iconButton}
                                onClick={() => {
                                    setActiveWorkspace('template');
                                    setTemplateForm(emptyTemplateForm());
                                }}
                                aria-label="Новый шаблон"
                            >
                                <Plus size={15} />
                            </button>
                        </div>
                        <div className={`${styles.list} ${styles.sidebarList}`}>
                            {filteredTemplates.length === 0 ? (
                                <div className={styles.emptyState}>Шаблоны не найдены.</div>
                            ) : filteredTemplates.map(template => (
                                <button
                                    key={template.id}
                                    type="button"
                                    data-button-height="auto"
                                    aria-label={`${template.name} ${template.artifactType}`}
                                    className={activeWorkspace === 'template' && selectedTemplate?.id === template.id ? styles.listItemActive : styles.listItem}
                                    onClick={() => {
                                        setActiveWorkspace('template');
                                        setTemplateForm(templateToForm(template, skills, validators));
                                    }}
                                >
                                    <strong>{template.name}</strong>
                                    <span>{template.artifactType}</span>
                                    <div className={styles.itemBadges}>
                                        <small className={template.enabled === false ? styles.statusBadgeMuted : styles.statusBadgeOk}>
                                            {template.enabled === false ? 'Откл.' : 'Вкл.'}
                                        </small>
                                        <small>{templateSkillCount(template)} навыка</small>
                                        <small>{templateValidatorCount(template)} проверок</small>
                                    </div>
                                </button>
                            ))}
                        </div>
                    </section>
                    )}

                    {activePageTab === 'skills' && (
                    <section className={styles.sidebarSection}>
                        <div className={styles.paneHeader}>
                            <h2>Навыки <span>{filteredSkills.length}/{skills.length}</span></h2>
                            <button
                                type="button"
                                className={styles.iconButton}
                                onClick={() => {
                                    setActiveWorkspace('skill');
                                    setSkillForm(emptySkillForm());
                                }}
                                aria-label="Новый навык"
                            >
                                <Plus size={15} />
                            </button>
                        </div>
                        <div className={`${styles.list} ${styles.sidebarList}`}>
                            {filteredSkills.length === 0 ? (
                                <div className={styles.emptyState}>Навыки не найдены.</div>
                            ) : filteredSkills.map(skill => (
                                <button
                                    key={skill.id}
                                    type="button"
                                    data-button-height="auto"
                                    aria-label={`${skill.name} ${skill.skillType}`}
                                    className={activeWorkspace === 'skill' && selectedSkill?.id === skill.id ? styles.listItemActive : styles.listItem}
                                    onClick={() => {
                                        setActiveWorkspace('skill');
                                        setSkillForm(skillToForm(skill));
                                    }}
                                >
                                    <strong>{skill.name}</strong>
                                    <span>{skill.skillType}</span>
                                    <div className={styles.itemBadges}>
                                        <small className={skill.status === 'STABLE' ? styles.statusBadgeOk : styles.statusBadgeMuted}>
                                            {optionLabel(STATUS_OPTIONS, skill.status)}
                                        </small>
                                    </div>
                                </button>
                            ))}
                        </div>
                    </section>
                    )}

                    {activePageTab === 'validators' && (
                    <section className={styles.sidebarSection}>
                        <div className={styles.paneHeader}>
                            <h2>Проверки <span>{filteredValidators.length}/{validators.length}</span></h2>
                            <button
                                type="button"
                                className={styles.iconButton}
                                onClick={() => {
                                    setActiveWorkspace('validator');
                                    setValidatorForm(emptyValidatorForm());
                                }}
                                aria-label="Новая проверка"
                            >
                                <Plus size={15} />
                            </button>
                        </div>
                        <div className={`${styles.list} ${styles.sidebarList}`}>
                            {filteredValidators.length === 0 ? (
                                <div className={styles.emptyState}>Проверки не найдены.</div>
                            ) : filteredValidators.map(validator => (
                                <button
                                    key={validator.id}
                                    type="button"
                                    data-button-height="auto"
                                    aria-label={`${validator.name} ${validator.validatorType} ${validator.severity}`}
                                    className={activeWorkspace === 'validator' && selectedValidator?.id === validator.id ? styles.listItemActive : styles.listItem}
                                    onClick={() => {
                                        setActiveWorkspace('validator');
                                        setValidatorForm(validatorToForm(validator));
                                    }}
                                >
                                    <strong>{validator.name}</strong>
                                    <span>{validator.validatorType} / {validator.severity}</span>
                                    <div className={styles.itemBadges}>
                                        <small className={validator.blocking ? styles.statusBadgeWarning : styles.statusBadgeMuted}>
                                            {validator.blocking ? 'Блок.' : 'Мягкая'}
                                        </small>
                                        <small>{optionLabel(SEVERITY_OPTIONS, validator.severity)}</small>
                                    </div>
                                </button>
                            ))}
                        </div>
                    </section>
                    )}
                </aside>

                <section className={styles.builderPane}>
                    {activeWorkspace === 'template' ? (
                        <>
                    <div className={styles.paneHeader}>
                        <h2>Конструктор шаблона</h2>
                        <Button
                            variant="primary"
                            size="small"
                            icon={isSaving ? <Loader2 size={14} className={styles.spinner} /> : <Save size={14} />}
                            onClick={() => void saveTemplate()}
                            disabled={isSaving || isLoading}
                        >
                            Сохранить шаблон
                        </Button>
                    </div>
                    <section className={selectedTemplateIssueCount > 0 ? styles.workspaceSummaryWarning : styles.workspaceSummary}>
                        <div>
                            <span>Состояние</span>
                            <strong>{selectedTemplateIssueCount > 0 ? `${selectedTemplateIssueCount} сигнала внимания` : 'Готов к использованию'}</strong>
                        </div>
                        <div>
                            <span>Связка</span>
                            <strong>{templateForm.skillKeys.length} навыков / {templateForm.validatorKeys.length} проверок</strong>
                        </div>
                        <div>
                            <span>Контракт</span>
                            <strong>{selectedTemplateContract ? `${selectedTemplateContract.artifactType} v${selectedTemplateContract.schemaVersion}` : 'не найден'}</strong>
                        </div>
                        <div>
                            <span>Источники</span>
                            <strong>{selectedSourceTypes.length > 0 ? selectedSourceTypes.join(', ') : 'не заданы'}</strong>
                        </div>
                    </section>
                    {featureFlags.length > 0 && (
                        <section className={styles.releasePanel}>
                            <div className={styles.selectorHeader}>
                                <Sparkles size={15} />
                                <strong>Выкатка</strong>
                                <small>{featureFlags.filter(flag => flag.enabled).length}/{featureFlags.length} включено</small>
                            </div>
                            <div className={styles.releaseFlagsGrid}>
                                {featureFlags.map(flag => (
                                    <label key={flag.key} className={styles.flagRow}>
                                        <input
                                            type="checkbox"
                                            checked={flag.enabled}
                                            onChange={() => void toggleFeatureFlag(flag)}
                                        />
                                        <span>
                                            <strong>{flag.key}</strong>
                                            <small>{flag.description}</small>
                                        </span>
                                    </label>
                                ))}
                            </div>
                        </section>
                    )}
                    <section className={styles.agentPassport}>
                        <div className={styles.passportHeader}>
                            <Bot size={15} />
                            <strong>Паспорт агента</strong>
                            <span>{templateForm.key || 'новый шаблон'}</span>
                        </div>
                        <div className={styles.roleGrid}>
                            <article>
                                <span>Шаблон</span>
                                <strong>{templateForm.artifactType}</strong>
                                <small>{templateForm.enabled ? 'enabled' : 'disabled'}</small>
                            </article>
                            <article>
                                <span>Контракт</span>
                                <strong>{selectedTemplateContract ? `v${selectedTemplateContract.schemaVersion}` : 'нет'}</strong>
                                <small>{hasSchemaProperties(selectedTemplateContract?.jsonSchema) ? 'payload schema' : 'schema empty'}</small>
                            </article>
                            <article>
                                <span>Навыки</span>
                                <strong>{selectedTemplateSkills.length}</strong>
                                <small>{outputContractSchemaCount} schema-фрагм.</small>
                            </article>
                            <article>
                                <span>Проверки</span>
                                <strong>{selectedTemplateValidators.length}</strong>
                                <small>{blockingSelectedValidatorCount} blocking</small>
                            </article>
                        </div>
                        <div className={styles.assemblyFlow}>
                            {assemblyStages.map((stage, index) => (
                                <React.Fragment key={stage.label}>
                                    <div className={stage.ok ? styles.assemblyStepReady : styles.assemblyStepWarn}>
                                        <span>{stage.label}</span>
                                        <strong>{stage.value}</strong>
                                    </div>
                                    {index < assemblyStages.length - 1 && <span className={styles.assemblyConnector}>→</span>}
                                </React.Fragment>
                            ))}
                        </div>
                    </section>
                    <div className={styles.readinessGrid}>
                        <section className={styles.readinessPanel}>
                            <div className={styles.selectorHeader}>
                                <CheckCircle2 size={15} />
                                <strong>OpenAI-readiness</strong>
                                <small>{readinessItems.filter(item => item.ok).length}/{readinessItems.length}</small>
                            </div>
                            <div className={styles.readinessList}>
                                {readinessItems.map(item => (
                                    <div key={item.label} className={item.ok ? styles.readinessItemOk : styles.readinessItemWarn}>
                                        {item.ok ? <CheckCircle2 size={14} /> : <AlertTriangle size={14} />}
                                        <span>{item.label}</span>
                                        <strong>{item.detail}</strong>
                                    </div>
                                ))}
                            </div>
                            {templateWarnings.length > 0 && (
                                <div className={styles.preflightWarnings}>
                                    {templateWarnings.map(warning => (
                                        <span key={warning}>{warning}</span>
                                    ))}
                                </div>
                            )}
                        </section>
                        <section className={styles.schemaPreviewPanel}>
                            <div className={styles.selectorHeader}>
                                <ListFilter size={15} />
                                <strong>Формат ответа LLM</strong>
                                <small>{responseSchemaPreview ? 'json_schema strict' : 'json_object'}</small>
                            </div>
                            {schemaPreviewText ? (
                                <pre>{schemaPreviewText}</pre>
                            ) : (
                                <div className={styles.emptyState}>JSON Schema не собрана.</div>
                            )}
                        </section>
                    </div>
                    <div className={styles.formGrid}>
                        <label className={styles.field}>
                            Ключ
                            <input value={templateForm.key} onChange={event => setTemplateForm(current => ({ ...current, key: event.target.value }))} />
                        </label>
                        <label className={styles.field}>
                            Название
                            <input value={templateForm.name} onChange={event => setTemplateForm(current => ({ ...current, name: event.target.value }))} />
                        </label>
                        <label className={styles.field}>
                            Тип артефакта
                            <input value={templateForm.artifactType} onChange={event => setTemplateForm(current => ({ ...current, artifactType: event.target.value }))} />
                        </label>
                        <label className={styles.field}>
                            Контракт
                            <select value={templateForm.artifactContractId} onChange={event => setTemplateForm(current => ({ ...current, artifactContractId: event.target.value }))}>
                                <option value="">Последний по типу артефакта</option>
                                {contracts.map(contract => (
                                    <option key={contract.id} value={contract.id}>{contract.artifactType} / {contract.schemaVersion}</option>
                                ))}
                            </select>
                        </label>
                        <label className={`${styles.field} ${styles.full}`}>
                            Описание
                            <textarea value={templateForm.description} onChange={event => setTemplateForm(current => ({ ...current, description: event.target.value }))} rows={3} />
                        </label>
                    </div>

                    <section className={styles.policyQuickEdit}>
                        <div className={styles.selectorHeader}>
                            <Sparkles size={15} />
                            <strong>Источники</strong>
                        </div>
                        <div className={styles.sourceChoiceGrid}>
                            <div className={styles.sourceChoiceGroup}>
                                {SOURCE_TYPE_OPTIONS.map(option => (
                                    <label key={option.value} className={styles.checkRow}>
                                        <input
                                            type="checkbox"
                                            checked={selectedSourceTypes.includes(option.value)}
                                            onChange={() => updateInputPolicyArray('sourceTypes', option.value)}
                                        />
                                        <span>{option.label}</span>
                                    </label>
                                ))}
                            </div>
                            <div className={styles.sourceChoiceGroup}>
                                {FRAGMENT_TYPE_OPTIONS.map(option => (
                                    <label key={option.value} className={styles.checkRow}>
                                        <input
                                            type="checkbox"
                                            checked={selectedFragmentTypes.includes(option.value)}
                                            onChange={() => updateInputPolicyArray('preferredFragmentTypes', option.value)}
                                        />
                                        <span>{option.label}</span>
                                    </label>
                                ))}
                            </div>
                        </div>
                    </section>

                    <div className={styles.selectorGrid}>
                        <section className={styles.selectorBox}>
                            <div className={styles.selectorHeader}>
                                <Wrench size={15} />
                                <strong>Навыки</strong>
                            </div>
                            {skills.map(skill => (
                                <label key={skill.id} className={styles.checkRow}>
                                    <input
                                        type="checkbox"
                                        checked={templateForm.skillKeys.includes(skill.key)}
                                        onChange={() => setTemplateForm(current => ({ ...current, skillKeys: toggleKey(current.skillKeys, skill.key) }))}
                                    />
                                    <span>{skill.name}</span>
                                </label>
                            ))}
                        </section>
                        <section className={styles.selectorBox}>
                            <div className={styles.selectorHeader}>
                                <ShieldCheck size={15} />
                                <strong>Проверки</strong>
                            </div>
                            {validators.map(validator => (
                                <label key={validator.id} className={styles.checkRow}>
                                    <input
                                        type="checkbox"
                                        checked={templateForm.validatorKeys.includes(validator.key)}
                                        onChange={() => setTemplateForm(current => ({ ...current, validatorKeys: toggleKey(current.validatorKeys, validator.key) }))}
                                    />
                                    <span>{validator.name}</span>
                                </label>
                            ))}
                        </section>
                    </div>

                    <section className={styles.qualityGatePanel}>
                        <div className={styles.selectorHeader}>
                            <ShieldCheck size={15} />
                            <strong>Quality gate</strong>
                            <small>{blockingSelectedValidatorCount} blocking</small>
                        </div>
                        {selectedTemplateValidators.length === 0 ? (
                            <div className={styles.emptyState}>Проверки не выбраны.</div>
                        ) : (
                            <div className={styles.qualityGateTable}>
                                <span>Проверка</span>
                                <span>Тип</span>
                                <span>Severity</span>
                                <span>Gate</span>
                                <span>Mode</span>
                                <span>Blocking</span>
                                {selectedTemplateValidators.map(validator => (
                                    <React.Fragment key={validator.id}>
                                        <strong>{validator.name}</strong>
                                        <span>{validator.validatorType}</span>
                                        <span>{validator.severity}</span>
                                        <span>{validationModeFor(validator)}</span>
                                        <span>{gateModeFor(validator)}</span>
                                        <span>{validator.blocking ? 'да' : 'нет'}</span>
                                    </React.Fragment>
                                ))}
                            </div>
                        )}
                    </section>

                    <div className={styles.jsonGrid}>
                        <label className={`${styles.field} ${jsonErrors['template.inputPolicy'] ? styles.fieldInvalid : ''}`}>
                            Политика входных данных JSON
                            <textarea
                                value={templateForm.inputPolicyText}
                                onChange={event => {
                                    clearJsonError('template.inputPolicy');
                                    setTemplateForm(current => ({ ...current, inputPolicyText: event.target.value }));
                                }}
                                rows={7}
                            />
                            {jsonErrors['template.inputPolicy'] && <span className={styles.fieldError}>{jsonErrors['template.inputPolicy']}</span>}
                        </label>
                        <label className={`${styles.field} ${jsonErrors['template.reviewPolicy'] ? styles.fieldInvalid : ''}`}>
                            Политика ревью JSON
                            <textarea
                                value={templateForm.reviewPolicyText}
                                onChange={event => {
                                    clearJsonError('template.reviewPolicy');
                                    setTemplateForm(current => ({ ...current, reviewPolicyText: event.target.value }));
                                }}
                                rows={7}
                            />
                            {jsonErrors['template.reviewPolicy'] && <span className={styles.fieldError}>{jsonErrors['template.reviewPolicy']}</span>}
                        </label>
                        <label className={`${styles.field} ${jsonErrors['template.publishPolicy'] ? styles.fieldInvalid : ''}`}>
                            Политика публикации JSON
                            <textarea
                                value={templateForm.publishPolicyText}
                                onChange={event => {
                                    clearJsonError('template.publishPolicy');
                                    setTemplateForm(current => ({ ...current, publishPolicyText: event.target.value }));
                                }}
                                rows={7}
                            />
                            {jsonErrors['template.publishPolicy'] && <span className={styles.fieldError}>{jsonErrors['template.publishPolicy']}</span>}
                        </label>
                    </div>
                        </>
                    ) : activeWorkspace === 'skill' ? (
                        <>
                            <div className={styles.paneHeader}>
                                <h2>{skillForm.id ? 'Навык' : 'Новый навык'}</h2>
                                <div className={styles.catalogActions}>
                                    <Button
                                        variant="primary"
                                        size="small"
                                        icon={isSaving ? <Loader2 size={14} className={styles.spinner} /> : <Save size={14} />}
                                        onClick={() => void saveSkill()}
                                        disabled={isSaving || isLoading}
                                    >
                                        Сохранить навык
                                    </Button>
                                    <Button
                                        variant="danger"
                                        size="small"
                                        icon={<Trash2 size={14} />}
                                        onClick={() => void disableSelectedSkill()}
                                        disabled={!skillForm.id || isSaving || isLoading}
                                    >
                                        Отключить
                                    </Button>
                                </div>
                            </div>
                            <div className={styles.formGrid}>
                                <label className={styles.field}>
                                    Ключ
                                    <input value={skillForm.key} onChange={event => setSkillForm(current => ({ ...current, key: event.target.value }))} />
                                </label>
                                <label className={styles.field}>
                                    Название
                                    <input value={skillForm.name} onChange={event => setSkillForm(current => ({ ...current, name: event.target.value }))} />
                                </label>
                                <label className={styles.field}>
                                    Тип
                                    <select value={skillForm.skillType} onChange={event => setSkillForm(current => ({ ...current, skillType: event.target.value }))}>
                                        {SKILL_TYPE_OPTIONS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                                    </select>
                                </label>
                                <label className={styles.field}>
                                    Статус
                                    <select value={skillForm.status} onChange={event => setSkillForm(current => ({ ...current, status: event.target.value }))}>
                                        {STATUS_OPTIONS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                                    </select>
                                </label>
                                <label className={styles.field}>
                                    Версия
                                    <input value={skillForm.version} onChange={event => setSkillForm(current => ({ ...current, version: event.target.value }))} />
                                </label>
                                <label className={`${styles.field} ${styles.full}`}>
                                    Описание
                                    <textarea value={skillForm.description} onChange={event => setSkillForm(current => ({ ...current, description: event.target.value }))} rows={3} />
                                </label>
                                <label className={`${styles.field} ${styles.full}`}>
                                    Инструкция
                                    <textarea value={skillForm.instruction} onChange={event => setSkillForm(current => ({ ...current, instruction: event.target.value }))} rows={8} />
                                </label>
                            </div>
                            <div className={styles.jsonGrid}>
                                <label className={`${styles.field} ${jsonErrors['skill.inputContract'] ? styles.fieldInvalid : ''}`}>
                                    Входной контракт JSON
                                    <textarea
                                        value={skillForm.inputContractText}
                                        onChange={event => {
                                            clearJsonError('skill.inputContract');
                                            setSkillForm(current => ({ ...current, inputContractText: event.target.value }));
                                        }}
                                        rows={7}
                                    />
                                    {jsonErrors['skill.inputContract'] && <span className={styles.fieldError}>{jsonErrors['skill.inputContract']}</span>}
                                </label>
                                <label className={`${styles.field} ${jsonErrors['skill.outputContract'] ? styles.fieldInvalid : ''}`}>
                                    Выходной контракт JSON
                                    <textarea
                                        value={skillForm.outputContractText}
                                        onChange={event => {
                                            clearJsonError('skill.outputContract');
                                            setSkillForm(current => ({ ...current, outputContractText: event.target.value }));
                                        }}
                                        rows={7}
                                    />
                                    {jsonErrors['skill.outputContract'] && <span className={styles.fieldError}>{jsonErrors['skill.outputContract']}</span>}
                                </label>
                                <label className={`${styles.field} ${jsonErrors['skill.examples'] ? styles.fieldInvalid : ''}`}>
                                    Примеры JSON
                                    <textarea
                                        value={skillForm.examplesText}
                                        onChange={event => {
                                            clearJsonError('skill.examples');
                                            setSkillForm(current => ({ ...current, examplesText: event.target.value }));
                                        }}
                                        rows={7}
                                    />
                                    {jsonErrors['skill.examples'] && <span className={styles.fieldError}>{jsonErrors['skill.examples']}</span>}
                                </label>
                            </div>
                            <div className={styles.formGrid}>
                                <label className={`${styles.field} ${jsonErrors['skill.tests'] ? styles.fieldInvalid : ''}`}>
                                    Тесты JSON
                                    <textarea
                                        value={skillForm.testsText}
                                        onChange={event => {
                                            clearJsonError('skill.tests');
                                            setSkillForm(current => ({ ...current, testsText: event.target.value }));
                                        }}
                                        rows={6}
                                    />
                                    {jsonErrors['skill.tests'] && <span className={styles.fieldError}>{jsonErrors['skill.tests']}</span>}
                                </label>
                                <label className={styles.field}>
                                    Журнал изменений
                                    <textarea value={skillForm.changelog} onChange={event => setSkillForm(current => ({ ...current, changelog: event.target.value }))} rows={6} />
                                </label>
                            </div>
                            <section className={styles.versionPanel}>
                                <div className={styles.paneHeader}>
                                    <h2>Версии навыка</h2>
                                    {isVersionsLoading && <Loader2 size={14} className={styles.spinner} />}
                                </div>
                                {skillVersions.length > 0 && (
                                    <div className={styles.versionReportControls}>
                                        <label className={styles.field}>
                                            С версии
                                            <select
                                                aria-label="С версии"
                                                value={skillReportFromVersion}
                                                disabled={skillVersions.length < 2 || isSkillReportLoading}
                                                onChange={event => {
                                                    setSkillReportFromVersion(event.target.value);
                                                    setSkillVersionReport(null);
                                                }}
                                            >
                                                {skillVersions.map(version => (
                                                    <option key={version.id} value={version.version}>v{version.version}</option>
                                                ))}
                                            </select>
                                        </label>
                                        <label className={styles.field}>
                                            На версию
                                            <select
                                                aria-label="На версию"
                                                value={skillReportToVersion}
                                                disabled={skillVersions.length < 2 || isSkillReportLoading}
                                                onChange={event => {
                                                    setSkillReportToVersion(event.target.value);
                                                    setSkillVersionReport(null);
                                                }}
                                            >
                                                {skillVersions.map(version => (
                                                    <option key={version.id} value={version.version}>v{version.version}</option>
                                                ))}
                                            </select>
                                        </label>
                                        <Button
                                            variant="secondary"
                                            size="small"
                                            icon={isSkillReportLoading ? <Loader2 size={14} className={styles.spinner} /> : <GitCompare size={14} />}
                                            onClick={() => void loadSkillVersionReport()}
                                            disabled={
                                                isSkillReportLoading
                                                || skillVersions.length < 2
                                                || !skillReportFromVersion
                                                || !skillReportToVersion
                                                || skillReportFromVersion === skillReportToVersion
                                            }
                                        >
                                            Сравнить версии
                                        </Button>
                                    </div>
                                )}
                                {skillVersions.length === 1 && (
                                    <small className={styles.versionReportHint}>
                                        Для сравнения нужна минимум две версии навыка.
                                    </small>
                                )}
                                {skillVersionReport && (
                                    <div className={styles.versionReportSummary}>
                                        <strong>v{skillVersionReport.fromVersion} → v{skillVersionReport.toVersion}</strong>
                                        <div className={styles.reportGrid}>
                                            {[
                                                ['Инструкция', skillVersionReport.instructionChanged],
                                                ['Примеры', skillVersionReport.examplesChanged],
                                                ['Тесты', skillVersionReport.testsChanged],
                                                ['Статус', skillVersionReport.statusChanged],
                                                ['Журнал', skillVersionReport.changelogChanged],
                                            ].map(([label, changed]) => (
                                                <span key={String(label)}>{label}: {changed ? 'изменено' : 'без изменений'}</span>
                                            ))}
                                        </div>
                                        {Boolean(skillVersionReport.changeCategories?.length) && (
                                            <small>{skillVersionReport.changeCategories?.join(', ')}</small>
                                        )}
                                    </div>
                                )}
                                {skillVersions.length === 0 ? (
                                    <div className={styles.emptyState}>Версий пока нет.</div>
                                ) : (
                                    <div className={styles.versionList}>
                                        {skillVersions.map(version => (
                                            <button
                                                key={version.id}
                                                type="button"
                                                className={version.version === skillForm.version ? styles.versionItemActive : styles.versionItem}
                                                onClick={() => applySkillVersion(version)}
                                            >
                                                <strong>v{version.version}</strong>
                                                <span>{version.status}{version.updatedAt ? ` / ${new Date(version.updatedAt).toLocaleString('ru-RU')}` : ''}</span>
                                                {version.changelog && <small>{version.changelog}</small>}
                                            </button>
                                        ))}
                                    </div>
                                )}
                            </section>
                        </>
                    ) : (
                        <>
                            <div className={styles.paneHeader}>
                                <h2>{validatorForm.id ? 'Проверка' : 'Новая проверка'}</h2>
                                <div className={styles.catalogActions}>
                                    <Button
                                        variant="primary"
                                        size="small"
                                        icon={isSaving ? <Loader2 size={14} className={styles.spinner} /> : <Save size={14} />}
                                        onClick={() => void saveValidator()}
                                        disabled={isSaving || isLoading}
                                    >
                                        Сохранить проверку
                                    </Button>
                                    <Button
                                        variant="danger"
                                        size="small"
                                        icon={<Trash2 size={14} />}
                                        onClick={() => void disableSelectedValidator()}
                                        disabled={!validatorForm.id || isSaving || isLoading}
                                    >
                                        Отключить
                                    </Button>
                                </div>
                            </div>
                            <div className={styles.formGrid}>
                                <label className={styles.field}>
                                    Ключ
                                    <input value={validatorForm.key} onChange={event => setValidatorForm(current => ({ ...current, key: event.target.value }))} />
                                </label>
                                <label className={styles.field}>
                                    Название
                                    <input value={validatorForm.name} onChange={event => setValidatorForm(current => ({ ...current, name: event.target.value }))} />
                                </label>
                                <label className={styles.field}>
                                    Тип
                                    <select value={validatorForm.validatorType} onChange={event => setValidatorForm(current => ({ ...current, validatorType: event.target.value }))}>
                                        {VALIDATOR_TYPE_OPTIONS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                                    </select>
                                </label>
                                <label className={styles.field}>
                                    Критичность
                                    <select value={validatorForm.severity} onChange={event => setValidatorForm(current => ({ ...current, severity: event.target.value }))}>
                                        {SEVERITY_OPTIONS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                                    </select>
                                </label>
                                <label className={styles.field}>
                                    Статус
                                    <select value={validatorForm.status} onChange={event => setValidatorForm(current => ({ ...current, status: event.target.value }))}>
                                        {STATUS_OPTIONS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                                    </select>
                                </label>
                                <label className={styles.checkbox}>
                                    <input type="checkbox" checked={validatorForm.blocking} onChange={event => setValidatorForm(current => ({ ...current, blocking: event.target.checked }))} />
                                    Блокирующая
                                </label>
                                <label className={`${styles.field} ${styles.full}`}>
                                    Описание
                                    <textarea value={validatorForm.description} onChange={event => setValidatorForm(current => ({ ...current, description: event.target.value }))} rows={3} />
                                </label>
                            </div>
                            <div className={styles.selectorGrid}>
                                <label className={`${styles.field} ${jsonErrors['validator.ruleConfig'] ? styles.fieldInvalid : ''}`}>
                                    Конфигурация правила JSON
                                    <textarea
                                        value={validatorForm.ruleConfigText}
                                        onChange={event => {
                                            clearJsonError('validator.ruleConfig');
                                            setValidatorForm(current => ({ ...current, ruleConfigText: event.target.value }));
                                        }}
                                        rows={10}
                                    />
                                    {jsonErrors['validator.ruleConfig'] && <span className={styles.fieldError}>{jsonErrors['validator.ruleConfig']}</span>}
                                </label>
                                <label className={`${styles.field} ${jsonErrors['validator.inputContract'] ? styles.fieldInvalid : ''}`}>
                                    Входной контракт JSON
                                    <textarea
                                        value={validatorForm.inputContractText}
                                        onChange={event => {
                                            clearJsonError('validator.inputContract');
                                            setValidatorForm(current => ({ ...current, inputContractText: event.target.value }));
                                        }}
                                        rows={10}
                                    />
                                    {jsonErrors['validator.inputContract'] && <span className={styles.fieldError}>{jsonErrors['validator.inputContract']}</span>}
                                </label>
                            </div>
                        </>
                    )}
                </section>

            </main>
            )}
        </div>
    );
};

export default KnowledgeArtifactAgentsPage;
