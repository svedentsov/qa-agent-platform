import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
    AlertCircle,
    ArrowDown,
    ArrowLeft,
    ArrowUp,
    CheckCircle,
    Edit3,
    FileText,
    History,
    Loader2,
    Plus,
    RefreshCw,
    RotateCcw,
    Save,
    Sparkles,
    Trash2,
    X,
} from 'lucide-react';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import { Content } from '../../../components/containers';
import {
    CHECKBOX_COLUMN_WIDTH,
    ColumnDef,
    DataTable,
    useTableSettings,
} from '../../../components/table';
import tableStyles from '../../../components/table/styles/Table.module.css';
import { DataTableToolbar, SearchInput } from '../../../components/table-toolbar';
import { RowActionItem, RowActionsMenu } from '../../../components/menu';
import { useRouter } from '../../../hooks/useRouter';
import { useThemeStore } from '../../../state/useThemeStore';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { naturalSortCompare } from '../../../utils/formatters';
import type {
    KnowledgeDecompositionCategory,
    KnowledgeDecompositionCategoryConflict,
    KnowledgeDecompositionCategoryMetadata,
    KnowledgeDecompositionCategorySimulationResponse,
    KnowledgeDecompositionCategoryScope,
    KnowledgeDecompositionCategorySuggestionResponse,
    KnowledgeDecompositionCategoryVersion,
    KnowledgeDecompositionCategoryVersionHistory,
    UpsertKnowledgeDecompositionCategoryRequest,
} from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeDecompositionCategoriesPage.module.css';

type CategoryFormState = {
    id?: string;
    key: string;
    name: string;
    description: string;
    formationRules: string;
    outputTemplateFields: string;
    validationRequiredAny: string;
    matchingKeywords: string;
    matchingPatterns: string;
    examplesPlain: string;
    outputTemplateText: string;
    validationRulesText: string;
    matchingHintsText: string;
    examplesText: string;
    defaultFragmentType: string;
    defaultRequirementType: string;
    defaultPriority: string;
    enabled: boolean;
    sortOrder: number;
    scopeType: KnowledgeDecompositionCategoryScope;
};

const emptyForm = (scopeType: KnowledgeDecompositionCategoryScope = 'GLOBAL'): CategoryFormState => ({
    key: '',
    name: '',
    description: '',
    formationRules: '',
    outputTemplateFields: '',
    validationRequiredAny: '',
    matchingKeywords: '',
    matchingPatterns: '',
    examplesPlain: '',
    outputTemplateText: '{}',
    validationRulesText: '{}',
    matchingHintsText: '{\n  "keywords": []\n}',
    examplesText: '[]',
    defaultFragmentType: '',
    defaultRequirementType: '',
    defaultPriority: '',
    enabled: true,
    sortOrder: 0,
    scopeType,
});

const withMetadataDefaults = (
    form: CategoryFormState,
    metadata?: KnowledgeDecompositionCategoryMetadata | null,
): CategoryFormState => ({
    ...form,
    defaultFragmentType: form.defaultFragmentType || metadata?.fragmentTypes?.[0] || '',
    defaultRequirementType: form.defaultRequirementType || metadata?.requirementTypes?.[0] || '',
    defaultPriority: form.defaultPriority || metadata?.priorities?.[0] || '',
});

const jsonText = (value: unknown, fallback: string) => {
    if (value === undefined || value === null) {
        return fallback;
    }
    try {
        return JSON.stringify(value, null, 2);
    } catch {
        return fallback;
    }
};

const splitList = (value: string) => value
    .split(/[\n,;]+/)
    .map((item) => item.trim())
    .filter(Boolean);

const templateFieldsText = (value: unknown) => {
    if (!value || typeof value !== 'object' || Array.isArray(value)) {
        return '';
    }
    return Object.entries(value as Record<string, unknown>)
        .map(([key, item]) => {
            if (typeof item === 'string' && item.trim()) {
                return `${key}: ${item}`;
            }
            return key;
        })
        .join('\n');
};

const templateFromFields = (value: string): Record<string, unknown> => {
    return value
        .split('\n')
        .map((line) => line.trim())
        .filter(Boolean)
        .reduce<Record<string, unknown>>((result, line) => {
            const [rawKey, ...descriptionParts] = line.split(':');
            const key = rawKey.trim();
            if (!key) {
                return result;
            }
            result[key] = descriptionParts.join(':').trim();
            return result;
        }, {});
};

const listFromJsonArray = (value: unknown, key: string) => {
    if (!value || typeof value !== 'object' || Array.isArray(value)) {
        return '';
    }
    const item = (value as Record<string, unknown>)[key];
    return Array.isArray(item) ? item.map(String).join(', ') : '';
};

const examplesPlainText = (value: unknown) => {
    if (!Array.isArray(value)) {
        return '';
    }
    return value.map((item) => {
        if (typeof item === 'string') {
            return item;
        }
        try {
            return JSON.stringify(item);
        } catch {
            return String(item);
        }
    }).join('\n');
};

const toForm = (category: KnowledgeDecompositionCategory): CategoryFormState => ({
    id: category.id,
    key: category.key,
    name: category.name,
    description: category.description,
    formationRules: category.formationRules ?? '',
    outputTemplateFields: templateFieldsText(category.outputTemplate),
    validationRequiredAny: listFromJsonArray(category.validationRules, 'requiredAny'),
    matchingKeywords: listFromJsonArray(category.matchingHints, 'keywords'),
    matchingPatterns: listFromJsonArray(category.matchingHints, 'patterns'),
    examplesPlain: examplesPlainText(category.examples),
    outputTemplateText: jsonText(category.outputTemplate, '{}'),
    validationRulesText: jsonText(category.validationRules, '{}'),
    matchingHintsText: jsonText(category.matchingHints, '{}'),
    examplesText: jsonText(category.examples, '[]'),
    defaultFragmentType: category.defaultFragmentType,
    defaultRequirementType: category.defaultRequirementType ?? '',
    defaultPriority: category.defaultPriority ?? '',
    enabled: category.enabled,
    sortOrder: category.sortOrder,
    scopeType: category.scopeType,
});

const requestToForm = (
    request: UpsertKnowledgeDecompositionCategoryRequest,
    current: CategoryFormState,
): CategoryFormState => ({
    ...current,
    key: request.key ?? current.key,
    name: request.name ?? current.name,
    description: request.description ?? current.description,
    formationRules: request.formationRules ?? current.formationRules,
    outputTemplateFields: templateFieldsText(request.outputTemplate),
    validationRequiredAny: listFromJsonArray(request.validationRules, 'requiredAny'),
    matchingKeywords: listFromJsonArray(request.matchingHints, 'keywords'),
    matchingPatterns: listFromJsonArray(request.matchingHints, 'patterns'),
    examplesPlain: examplesPlainText(request.examples),
    outputTemplateText: jsonText(request.outputTemplate, '{}'),
    validationRulesText: jsonText(request.validationRules, '{}'),
    matchingHintsText: jsonText(request.matchingHints, '{}'),
    examplesText: jsonText(request.examples, '[]'),
    defaultFragmentType: request.defaultFragmentType ?? current.defaultFragmentType,
    defaultRequirementType: request.defaultRequirementType ?? '',
    defaultPriority: request.defaultPriority ?? '',
    enabled: request.enabled ?? current.enabled,
    sortOrder: request.sortOrder ?? current.sortOrder,
    scopeType: request.scopeType ?? current.scopeType,
});

const parseJson = (text: string, fallback: unknown) => {
    const trimmed = text.trim();
    if (!trimmed) {
        return fallback;
    }
    return JSON.parse(trimmed);
};

const categoryJsonFields = (form: CategoryFormState) => {
    const outputTemplateFields = templateFromFields(form.outputTemplateFields);
    const requiredAny = splitList(form.validationRequiredAny);
    const keywords = splitList(form.matchingKeywords);
    const patterns = splitList(form.matchingPatterns);
    const examples = form.examplesPlain
        .split('\n')
        .map((line) => line.trim())
        .filter(Boolean);

    const validationRules = {
        ...(parseJson(form.validationRulesText, {}) as Record<string, unknown>),
        ...(requiredAny.length > 0 ? { requiredAny } : {}),
    };
    const matchingHints = {
        ...(parseJson(form.matchingHintsText, {}) as Record<string, unknown>),
        ...(keywords.length > 0 ? { keywords } : {}),
        ...(patterns.length > 0 ? { patterns } : {}),
    };

    return {
        outputTemplate: Object.keys(outputTemplateFields).length > 0
            ? outputTemplateFields
            : parseJson(form.outputTemplateText, {}),
        validationRules,
        matchingHints,
        examples: examples.length > 0 ? examples : parseJson(form.examplesText, []),
    };
};

const categoryRequest = (
    form: CategoryFormState,
    selectedSpaceId?: string | null,
): UpsertKnowledgeDecompositionCategoryRequest => {
    const jsonFields = categoryJsonFields(form);
    return {
        key: form.key.trim().toUpperCase().replace(/[-\s]+/g, '_'),
        name: form.name.trim(),
        description: form.description.trim(),
        formationRules: form.formationRules.trim(),
        outputTemplate: jsonFields.outputTemplate as Record<string, any>,
        validationRules: jsonFields.validationRules as Record<string, any>,
        matchingHints: jsonFields.matchingHints as Record<string, any>,
        examples: jsonFields.examples,
        defaultFragmentType: form.defaultFragmentType,
        defaultRequirementType: form.defaultRequirementType || null,
        defaultPriority: form.defaultPriority || null,
        enabled: form.enabled,
        sortOrder: form.sortOrder,
        scopeType: form.scopeType,
        spaceId: form.scopeType === 'SPACE' ? selectedSpaceId ?? null : null,
        projectId: null,
    };
};

type FieldErrors = Record<string, string[]>;

const addFieldError = (errors: FieldErrors, field: string, message: string) => {
    errors[field] = [...(errors[field] ?? []), message];
};

const hasFieldErrors = (errors: FieldErrors) => Object.values(errors).some((items) => items.length > 0);

const normalizeKey = (value: string) => value.trim().toUpperCase().replace(/[-\s]+/g, '_');

const mergeFieldErrors = (...items: Array<FieldErrors | undefined | null>): FieldErrors => {
    return items.reduce<FieldErrors>((result, current) => {
        Object.entries(current ?? {}).forEach(([field, messages]) => {
            result[field] = [...(result[field] ?? []), ...messages].filter(Boolean);
        });
        return result;
    }, {});
};

const validateJsonField = (errors: FieldErrors, field: string, text: string, expected: 'object' | 'array') => {
    if (!text.trim()) {
        return;
    }
    try {
        const parsed = JSON.parse(text);
        if (expected === 'object' && (!parsed || typeof parsed !== 'object' || Array.isArray(parsed))) {
            addFieldError(errors, field, 'Ожидается JSON-объект.');
        }
        if (expected === 'array' && !Array.isArray(parsed)) {
            addFieldError(errors, field, 'Ожидается JSON-массив.');
        }
    } catch (jsonError) {
        const message = jsonError instanceof Error ? jsonError.message : 'Некорректный JSON.';
        addFieldError(errors, field, message);
    }
};

const validateCategoryForm = (
    form: CategoryFormState,
    metadata: KnowledgeDecompositionCategoryMetadata | null,
): FieldErrors => {
    const errors: FieldErrors = {};
    const key = normalizeKey(form.key);
    if (!key) {
        addFieldError(errors, 'key', 'Ключ обязателен.');
    } else if (!/^[A-Z][A-Z0-9_]*$/.test(key)) {
        addFieldError(errors, 'key', 'Используйте UPPER_SNAKE_CASE.');
    }
    if (!form.name.trim()) {
        addFieldError(errors, 'name', 'Название обязательно.');
    }
    if (!form.description.trim()) {
        addFieldError(errors, 'description', 'Описание обязательно.');
    }
    if (!form.defaultFragmentType) {
        addFieldError(errors, 'defaultFragmentType', 'Выберите fragment type.');
    } else if (metadata?.fragmentTypes?.length && !metadata.fragmentTypes.includes(form.defaultFragmentType)) {
        addFieldError(errors, 'defaultFragmentType', 'Fragment type отсутствует в справочнике.');
    }
    if (form.defaultRequirementType && metadata?.requirementTypes?.length && !metadata.requirementTypes.includes(form.defaultRequirementType)) {
        addFieldError(errors, 'defaultRequirementType', 'Requirement type отсутствует в справочнике.');
    }
    if (form.defaultPriority && metadata?.priorities?.length && !metadata.priorities.includes(form.defaultPriority)) {
        addFieldError(errors, 'defaultPriority', 'Приоритет отсутствует в справочнике.');
    }
    validateJsonField(errors, 'outputTemplateText', form.outputTemplateText, 'object');
    validateJsonField(errors, 'validationRulesText', form.validationRulesText, 'object');
    validateJsonField(errors, 'matchingHintsText', form.matchingHintsText, 'object');
    validateJsonField(errors, 'examplesText', form.examplesText, 'array');
    splitList(form.matchingPatterns).forEach((pattern) => {
        try {
            new RegExp(pattern);
        } catch (regexError) {
            const message = regexError instanceof Error ? regexError.message : 'Некорректный regex.';
            addFieldError(errors, 'matchingPatterns', `${pattern}: ${message}`);
        }
    });
    return errors;
};

const localCategoryConflicts = (
    form: CategoryFormState,
    categories: KnowledgeDecompositionCategory[],
    selectedId: string | null,
): KnowledgeDecompositionCategoryConflict[] => {
    const keywords = splitList(form.matchingKeywords).map((item) => item.toLowerCase());
    const patterns = splitList(form.matchingPatterns).map((item) => item.toLowerCase());
    if (keywords.length === 0 && patterns.length === 0) {
        return [];
    }
    return categories
        .filter((category) => category.id !== selectedId)
        .flatMap((category) => {
            const categoryKeywords = Array.isArray(category.matchingHints?.keywords)
                ? category.matchingHints.keywords.map((item: unknown) => String(item).toLowerCase())
                : [];
            const categoryPatterns = Array.isArray(category.matchingHints?.patterns)
                ? category.matchingHints.patterns.map((item: unknown) => String(item).toLowerCase())
                : [];
            const sharedKeywords = keywords.filter((keyword) => categoryKeywords.includes(keyword));
            const sharedPatterns = patterns.filter((pattern) => categoryPatterns.includes(pattern));
            return [
                ...sharedKeywords.map((keyword) => ({
                    categoryKey: category.key,
                    categoryName: category.name,
                    conflictType: 'SHARED_KEYWORD',
                    field: 'matchingKeywords',
                    value: keyword,
                    message: `Keyword уже есть в ${category.key}`,
                })),
                ...sharedPatterns.map((pattern) => ({
                    categoryKey: category.key,
                    categoryName: category.name,
                    conflictType: 'SHARED_PATTERN',
                    field: 'matchingPatterns',
                    value: pattern,
                    message: `Pattern уже есть в ${category.key}`,
                })),
            ];
        });
};

const formatDate = (value?: string | null) => {
    if (!value) {
        return '—';
    }
    return new Date(value).toLocaleString('ru-RU');
};

const compactValue = (value: unknown) => {
    if (value === undefined || value === null || value === '') {
        return '-';
    }
    if (typeof value === 'string') {
        return value.length > 80 ? `${value.slice(0, 80)}...` : value;
    }
    try {
        const serialized = JSON.stringify(value);
        return serialized.length > 80 ? `${serialized.slice(0, 80)}...` : serialized;
    } catch {
        return String(value);
    }
};

const sortCategories = (
    items: KnowledgeDecompositionCategory[],
    sortState: { field: string; desc: boolean },
) => {
    if (!sortState.field) {
        return items;
    }

    return [...items].sort((a, b) => {
        const valA = (a as Record<string, unknown>)[sortState.field];
        const valB = (b as Record<string, unknown>)[sortState.field];

        if (typeof valA === 'string' && typeof valB === 'string') {
            const dateA = Date.parse(valA);
            const dateB = Date.parse(valB);
            if (!Number.isNaN(dateA) && !Number.isNaN(dateB)) {
                return sortState.desc ? dateB - dateA : dateA - dateB;
            }
        }

        if (typeof valA === 'string' && typeof valB === 'string') {
            const comparison = naturalSortCompare(valA, valB);
            return sortState.desc ? -comparison : comparison;
        }

        if (typeof valA === 'number' && typeof valB === 'number') {
            return sortState.desc ? valB - valA : valA - valB;
        }

        return 0;
    });
};

const shouldIgnoreCategoryArrowNavigation = (target: EventTarget | null) => {
    if (!(target instanceof HTMLElement)) {
        return false;
    }

    return Boolean(target.closest('input, textarea, select, [contenteditable="true"], [role="textbox"]'));
};

const shortScope = (category: KnowledgeDecompositionCategory) => {
    if (category.scopeType === 'SPACE') {
        return 'SPACE';
    }
    if (category.scopeType === 'PROJECT') {
        return 'PROJECT';
    }
    return 'GLOBAL';
};

const CATEGORY_COLUMNS: ColumnDef<KnowledgeDecompositionCategory>[] = [
    { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
    { key: 'name', label: 'Название', width: 'minmax(220px, 1.6fr)', sortable: true, visible: true, order: 1 },
    { key: 'key', label: 'Key', width: 'minmax(150px, 0.9fr)', sortable: true, visible: true, order: 2 },
    { key: 'defaultFragmentType', label: 'Тип', width: 'minmax(150px, 0.9fr)', sortable: true, visible: true, order: 3 },
    { key: 'scopeType', label: 'Scope', width: '96px', sortable: true, visible: true, order: 4 },
    { key: 'enabled', label: 'Статус', width: '112px', sortable: true, visible: true, order: 5 },
    { key: 'sortOrder', label: 'Порядок', width: '92px', sortable: true, visible: true, order: 6, align: 'right' },
    { key: 'updatedAt', label: 'Обновлено', width: '160px', sortable: true, visible: true, order: 7, align: 'right' },
    { key: 'actions', label: '', width: '60px', sortable: false, visible: true, order: 8 },
];

type CategoryTitleCellProps = {
    category: KnowledgeDecompositionCategory;
    onClick: () => void;
};

const CategoryTitleCell: React.FC<CategoryTitleCellProps> = ({ category, onClick }) => (
    <button className={`${tableStyles.titleCell} ${styles.categoryTitleCell}`} type="button" onClick={onClick} aria-label={category.name}>
        <span className={`${tableStyles.titleLink} ${styles.categoryTitleName}`} title={category.name}>
            {category.name}
        </span>
        {category.description && (
            <span className={`${tableStyles.tags} ${styles.categoryTitleMeta}`} title={category.description}>
                {category.description}
            </span>
        )}
    </button>
);

const KnowledgeDecompositionCategoriesPage: React.FC = () => {
    const { navigate } = useRouter();
    const contentLayout = useThemeStore((state) => state.contentLayout);
    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    const [categories, setCategories] = useState<KnowledgeDecompositionCategory[]>([]);
    const [metadata, setMetadata] = useState<KnowledgeDecompositionCategoryMetadata | null>(null);
    const [form, setForm] = useState<CategoryFormState>(() => emptyForm(selectedSpaceId ? 'SPACE' : 'GLOBAL'));
    const [selectedId, setSelectedId] = useState<string | null>(null);
    const [searchTerm, setSearchTerm] = useState('');
    const [selectedTableIds, setSelectedTableIds] = useState<Set<string>>(new Set());
    const [sortState, setSortState] = useState({ field: 'sortOrder', desc: false });
    const [isEditorOpen, setIsEditorOpen] = useState(false);
    const [isLoading, setIsLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [isValidating, setIsValidating] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [validationMessages, setValidationMessages] = useState<string[]>([]);
    const [serverFieldErrors, setServerFieldErrors] = useState<FieldErrors>({});
    const [serverConflicts, setServerConflicts] = useState<KnowledgeDecompositionCategoryConflict[]>([]);
    const [simulationText, setSimulationText] = useState('');
    const [simulationResult, setSimulationResult] = useState<KnowledgeDecompositionCategorySimulationResponse | null>(null);
    const [isSimulating, setIsSimulating] = useState(false);
    const [assistantText, setAssistantText] = useState('');
    const [suggestion, setSuggestion] = useState<KnowledgeDecompositionCategorySuggestionResponse | null>(null);
    const [isSuggesting, setIsSuggesting] = useState(false);
    const [versionHistory, setVersionHistory] = useState<KnowledgeDecompositionCategoryVersionHistory | null>(null);
    const [isLoadingVersions, setIsLoadingVersions] = useState(false);
    const [isRollingBack, setIsRollingBack] = useState(false);
    const initializedScopeRef = useRef<string | null>(null);
    const {
        columns,
        isLoaded: areTableSettingsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
    } = useTableSettings<KnowledgeDecompositionCategory>('knowledge-decomposition-categories-table', CATEGORY_COLUMNS);

    const selectedCategory = useMemo(
        () => categories.find((category) => category.id === selectedId) ?? null,
        [categories, selectedId],
    );

    const enabledCount = useMemo(
        () => categories.filter((category) => category.enabled).length,
        [categories],
    );

    const filteredCategories = useMemo(() => {
        const query = searchTerm.trim().toLowerCase();
        if (!query) {
            return categories;
        }
        return categories.filter((category) => [
            category.name,
            category.description,
            category.key,
            category.defaultFragmentType,
            category.defaultRequirementType,
            category.defaultPriority,
            category.scopeType,
        ]
            .filter(Boolean)
            .some((value) => String(value).toLowerCase().includes(query)));
    }, [categories, searchTerm]);

    const sortedDisplayedCategories = useMemo(
        () => sortCategories(filteredCategories, sortState),
        [filteredCategories, sortState],
    );

    const visibleSelectedCount = useMemo(
        () => filteredCategories.filter((category) => selectedTableIds.has(category.id)).length,
        [filteredCategories, selectedTableIds],
    );

    const snapshotVersions = useMemo(
        () => (versionHistory?.versions ?? []).filter((version) => version.source !== 'CURRENT').slice(0, 6),
        [versionHistory?.versions],
    );

    const fragmentTypeOptions = useMemo(() => {
        const values = metadata?.fragmentTypes?.length
            ? metadata.fragmentTypes
            : categories.map((category) => category.defaultFragmentType).filter(Boolean);
        return Array.from(new Set(values));
    }, [categories, metadata?.fragmentTypes]);

    const requirementTypeOptions = useMemo(() => {
        const values = metadata?.requirementTypes?.length
            ? metadata.requirementTypes
            : categories.map((category) => category.defaultRequirementType).filter(Boolean) as string[];
        return ['', ...Array.from(new Set(values))];
    }, [categories, metadata?.requirementTypes]);

    const priorityOptions = useMemo(() => {
        const values = metadata?.priorities?.length
            ? metadata.priorities
            : categories.map((category) => category.defaultPriority).filter(Boolean) as string[];
        return ['', ...Array.from(new Set(values))];
    }, [categories, metadata?.priorities]);

    const scopeOptions = useMemo(() => {
        const values = metadata?.scopeTypes?.length ? metadata.scopeTypes : (['GLOBAL', 'SPACE'] as KnowledgeDecompositionCategoryScope[]);
        return values.filter((scope) => scope !== 'PROJECT');
    }, [metadata?.scopeTypes]);

    const selectableFragmentTypes = useMemo(() => (
        form.defaultFragmentType && !fragmentTypeOptions.includes(form.defaultFragmentType)
            ? [form.defaultFragmentType, ...fragmentTypeOptions]
            : fragmentTypeOptions
    ), [form.defaultFragmentType, fragmentTypeOptions]);

    const selectableRequirementTypes = useMemo(() => (
        form.defaultRequirementType && !requirementTypeOptions.includes(form.defaultRequirementType)
            ? [form.defaultRequirementType, ...requirementTypeOptions]
            : requirementTypeOptions
    ), [form.defaultRequirementType, requirementTypeOptions]);

    const selectablePriorities = useMemo(() => (
        form.defaultPriority && !priorityOptions.includes(form.defaultPriority)
            ? [form.defaultPriority, ...priorityOptions]
            : priorityOptions
    ), [form.defaultPriority, priorityOptions]);

    const localFieldErrors = useMemo(
        () => validateCategoryForm(form, metadata),
        [form, metadata],
    );

    const fieldErrors = useMemo(
        () => mergeFieldErrors(localFieldErrors, serverFieldErrors),
        [localFieldErrors, serverFieldErrors],
    );

    const conflictMessages = useMemo(
        () => [
            ...localCategoryConflicts(form, categories, selectedId),
            ...serverConflicts,
        ],
        [categories, form, selectedId, serverConflicts],
    );

    const renderFieldErrors = useCallback((field: string) => (
        fieldErrors[field]?.length
            ? <span className={styles.fieldError}>{fieldErrors[field].join(' ')}</span>
            : null
    ), [fieldErrors]);

    const loadVersions = useCallback(async (categoryId: string | null) => {
        if (!categoryId) {
            setVersionHistory(null);
            return;
        }
        setIsLoadingVersions(true);
        try {
            const response = await knowledgeApi.getKnowledgeDecompositionCategoryVersions(categoryId, 80);
            setVersionHistory(response);
        } catch {
            setVersionHistory(null);
        } finally {
            setIsLoadingVersions(false);
        }
    }, []);

    const loadCategories = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const response = await knowledgeApi.getKnowledgeDecompositionCategories({
                spaceId: selectedSpaceId ?? null,
                includeDisabled: true,
            });
            const scopeKey = selectedSpaceId ?? 'GLOBAL';
            setCategories(response);
            if (initializedScopeRef.current !== scopeKey && response.length > 0) {
                initializedScopeRef.current = scopeKey;
                setSelectedId(response[0].id);
                setForm(toForm(response[0]));
            }
        } catch (loadError) {
            const message = loadError instanceof Error ? loadError.message : 'Не удалось загрузить категории';
            setError(message);
            toast.error(message);
        } finally {
            setIsLoading(false);
        }
    }, [selectedSpaceId]);

    const loadMetadata = useCallback(async () => {
        try {
            const response = await knowledgeApi.getKnowledgeDecompositionCategoryMetadata();
            setMetadata(response);
            setForm((current) => {
                if (current.id || current.defaultFragmentType) {
                    return current;
                }
                return withMetadataDefaults(current, response);
            });
        } catch {
            setMetadata(null);
        }
    }, []);

    useEffect(() => {
        void loadCategories();
        void loadMetadata();
    }, [loadCategories, loadMetadata]);

    useEffect(() => {
        void loadVersions(selectedId);
    }, [loadVersions, selectedId]);

    useEffect(() => {
        if (!isEditorOpen) {
            return;
        }
        const handleKeyDown = (event: KeyboardEvent) => {
            if (event.key === 'Escape') {
                setIsEditorOpen(false);
            }
        };
        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, [isEditorOpen]);

    const selectCategory = useCallback((category: KnowledgeDecompositionCategory) => {
        setSelectedId(category.id);
        setForm(toForm(category));
        setIsEditorOpen(true);
        setValidationMessages([]);
        setServerFieldErrors({});
        setServerConflicts([]);
        setSimulationResult(null);
        setSuggestion(null);
    }, []);

    const navigateCategoryByOffset = useCallback((offset: -1 | 1) => {
        if (sortedDisplayedCategories.length === 0) {
            return;
        }

        const currentIndex = selectedId
            ? sortedDisplayedCategories.findIndex((category) => category.id === selectedId)
            : -1;
        const fallbackIndex = offset > 0 ? 0 : sortedDisplayedCategories.length - 1;
        const nextIndex = currentIndex === -1
            ? fallbackIndex
            : Math.max(0, Math.min(sortedDisplayedCategories.length - 1, currentIndex + offset));
        const nextCategory = sortedDisplayedCategories[nextIndex];

        if (nextCategory) {
            selectCategory(nextCategory);
        }
    }, [selectCategory, selectedId, sortedDisplayedCategories]);

    useEffect(() => {
        const handleKeyDown = (event: KeyboardEvent) => {
            if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
                return;
            }

            if (event.altKey || event.ctrlKey || event.metaKey || shouldIgnoreCategoryArrowNavigation(event.target)) {
                return;
            }

            event.preventDefault();
            navigateCategoryByOffset(event.key === 'ArrowDown' ? 1 : -1);
        };

        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, [navigateCategoryByOffset]);

    useEffect(() => {
        if (!selectedId) {
            return undefined;
        }

        const frameId = window.requestAnimationFrame(() => {
            const row = Array.from(document.querySelectorAll<HTMLElement>('[data-row-id]'))
                .find((element) => element.dataset.rowId === selectedId);
            if (typeof row?.scrollIntoView === 'function') {
                row.scrollIntoView({ block: 'nearest' });
            }
        });

        return () => window.cancelAnimationFrame(frameId);
    }, [selectedId, sortedDisplayedCategories]);

    const resetEditorDraft = useCallback(() => {
        setSelectedId(null);
        setForm(withMetadataDefaults(emptyForm(selectedSpaceId ? 'SPACE' : 'GLOBAL'), metadata));
        setValidationMessages([]);
        setServerFieldErrors({});
        setServerConflicts([]);
        setSimulationResult(null);
        setSuggestion(null);
        setVersionHistory(null);
        setError(null);
    }, [metadata, selectedSpaceId]);

    const startCreate = useCallback(() => {
        resetEditorDraft();
        setIsEditorOpen(true);
    }, [resetEditorDraft]);

    const handleValidate = useCallback(async () => {
        if (hasFieldErrors(localFieldErrors)) {
            setServerFieldErrors({});
            setValidationMessages(['Исправьте ошибки в полях категории.']);
            toast.error('Исправьте ошибки в полях категории');
            return;
        }
        setIsValidating(true);
        setError(null);
        try {
            const result = await knowledgeApi.validateKnowledgeDecompositionCategory(categoryRequest(form, selectedSpaceId));
            const messages = [...(result.errors ?? []), ...(result.warnings ?? [])];
            setServerFieldErrors(result.fieldErrors ?? {});
            setServerConflicts(result.conflicts ?? []);
            setValidationMessages(messages);
            toast[result.valid ? 'success' : 'error'](result.valid ? 'Категория валидна' : 'Категория требует исправлений');
        } catch (validationError) {
            const message = validationError instanceof Error ? validationError.message : 'Не удалось проверить категорию';
            setError(message);
            toast.error(message);
        } finally {
            setIsValidating(false);
        }
    }, [form, localFieldErrors, selectedSpaceId]);

    const handleSave = useCallback(async () => {
        if (hasFieldErrors(localFieldErrors)) {
            setValidationMessages(['Исправьте ошибки в полях категории.']);
            toast.error('Исправьте ошибки в полях категории');
            return;
        }
        setIsSaving(true);
        setError(null);
        try {
            const request = categoryRequest(form, selectedSpaceId);
            const saved = form.id
                ? await knowledgeApi.updateKnowledgeDecompositionCategory(form.id, request)
                : await knowledgeApi.createKnowledgeDecompositionCategory(request);
            toast.success(form.id ? 'Категория обновлена' : 'Категория создана');
            setValidationMessages([]);
            setServerFieldErrors({});
            setServerConflicts([]);
            setSelectedId(saved.id);
            setForm(toForm(saved));
            await loadCategories();
            await loadVersions(saved.id);
        } catch (saveError) {
            const message = saveError instanceof Error ? saveError.message : 'Не удалось сохранить категорию';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [form, loadCategories, loadVersions, localFieldErrors, selectedSpaceId]);

    const handleSimulate = useCallback(async () => {
        const text = simulationText.trim();
        if (!text) {
            setError('Введите пример текста для симуляции');
            return;
        }
        setIsSimulating(true);
        setError(null);
        try {
            const result = await knowledgeApi.simulateKnowledgeDecompositionCategory({
                text,
                spaceId: selectedSpaceId ?? null,
            });
            setSimulationResult(result);
            toast.success(result.categoryKey ? `Выбрана категория ${result.categoryKey}` : 'Симуляция выполнена');
        } catch (simulateError) {
            const message = simulateError instanceof Error ? simulateError.message : 'Не удалось выполнить симуляцию';
            setError(message);
            toast.error(message);
        } finally {
            setIsSimulating(false);
        }
    }, [selectedSpaceId, simulationText]);

    const handleSuggest = useCallback(async () => {
        const seedText = assistantText.trim() || simulationText.trim() || [
            form.name,
            form.description,
            form.formationRules,
            form.examplesPlain,
        ].filter(Boolean).join('\n');
        setIsSuggesting(true);
        setError(null);
        try {
            const response = await knowledgeApi.suggestKnowledgeDecompositionCategory({
                categoryId: selectedId,
                spaceId: selectedSpaceId ?? null,
                seedText,
                goal: selectedId ? 'Улучшить существующую категорию' : 'Создать рабочую категорию декомпозиции',
            });
            setSuggestion(response);
            toast.success('Предложение категории подготовлено');
        } catch (suggestError) {
            const message = suggestError instanceof Error ? suggestError.message : 'Не удалось подготовить предложение категории';
            setError(message);
            toast.error(message);
        } finally {
            setIsSuggesting(false);
        }
    }, [assistantText, form.description, form.examplesPlain, form.formationRules, form.name, selectedId, selectedSpaceId, simulationText]);

    const applySuggestion = useCallback(() => {
        if (!suggestion?.suggestion) {
            return;
        }
        setForm((current) => requestToForm(suggestion.suggestion, current));
        setValidationMessages([]);
        setServerFieldErrors({});
        setServerConflicts(suggestion.conflicts ?? []);
        toast.success('Предложение применено к форме');
    }, [suggestion]);

    const handleRollback = useCallback(async (version: KnowledgeDecompositionCategoryVersion) => {
        if (!selectedId || !version.runId) {
            return;
        }
        if (!window.confirm(`Откатить ${selectedCategory?.key ?? 'категорию'} к версии ${version.label}?`)) {
            return;
        }
        setIsRollingBack(true);
        setError(null);
        try {
            const saved = await knowledgeApi.rollbackKnowledgeDecompositionCategory(selectedId, {
                runId: version.runId,
                specHash: version.specHash,
            });
            setForm(toForm(saved));
            setSelectedId(saved.id);
            toast.success('Категория откатилась к snapshot');
            await loadCategories();
            await loadVersions(saved.id);
        } catch (rollbackError) {
            const message = rollbackError instanceof Error ? rollbackError.message : 'Не удалось откатить категорию';
            setError(message);
            toast.error(message);
        } finally {
            setIsRollingBack(false);
        }
    }, [loadCategories, loadVersions, selectedCategory?.key, selectedId]);

    const handleToggleEnabled = useCallback(async (category: KnowledgeDecompositionCategory) => {
        try {
            await knowledgeApi.updateKnowledgeDecompositionCategoryEnabled(category.id, { enabled: !category.enabled });
            toast.success(category.enabled ? 'Категория выключена' : 'Категория включена');
            await loadCategories();
        } catch (toggleError) {
            const message = toggleError instanceof Error ? toggleError.message : 'Не удалось изменить статус категории';
            setError(message);
            toast.error(message);
        }
    }, [loadCategories]);

    const handleDelete = useCallback(async (category: KnowledgeDecompositionCategory) => {
        if (!window.confirm(`Удалить категорию ${category.key}?`)) {
            return;
        }
        try {
            await knowledgeApi.deleteKnowledgeDecompositionCategory(category.id);
            toast.success('Категория удалена');
            if (selectedId === category.id) {
                resetEditorDraft();
                setIsEditorOpen(false);
            }
            await loadCategories();
        } catch (deleteError) {
            const message = deleteError instanceof Error ? deleteError.message : 'Не удалось удалить категорию';
            setError(message);
            toast.error(message);
        }
    }, [loadCategories, resetEditorDraft, selectedId]);

    const handleMove = useCallback(async (category: KnowledgeDecompositionCategory, direction: -1 | 1) => {
        const index = categories.findIndex((item) => item.id === category.id);
        const nextIndex = index + direction;
        if (index < 0 || nextIndex < 0 || nextIndex >= categories.length) {
            return;
        }
        const ordered = [...categories];
        const [item] = ordered.splice(index, 1);
        ordered.splice(nextIndex, 0, item);
        try {
            await knowledgeApi.reorderKnowledgeDecompositionCategories({ categoryIds: ordered.map((entry) => entry.id) });
            setCategories(ordered.map((entry, itemIndex) => ({ ...entry, sortOrder: (itemIndex + 1) * 10 })));
        } catch (moveError) {
            const message = moveError instanceof Error ? moveError.message : 'Не удалось изменить порядок категорий';
            setError(message);
            toast.error(message);
        }
    }, [categories]);

    const getItemId = useCallback((category: KnowledgeDecompositionCategory) => category.id, []);

    const visibleCategoryIds = useMemo(
        () => filteredCategories.map((category) => category.id),
        [filteredCategories],
    );

    const isAllSelected = filteredCategories.length > 0 && visibleSelectedCount === filteredCategories.length;
    const isIndeterminate = visibleSelectedCount > 0 && visibleSelectedCount < filteredCategories.length;

    const handleSelectRow = useCallback((id: string) => {
        setSelectedTableIds((current) => {
            const next = new Set(current);
            if (next.has(id)) {
                next.delete(id);
            } else {
                next.add(id);
            }
            return next;
        });
    }, []);

    const handleSelectAll = useCallback(() => {
        setSelectedTableIds((current) => {
            const next = new Set(current);
            if (visibleCategoryIds.length > 0 && visibleCategoryIds.every((id) => next.has(id))) {
                visibleCategoryIds.forEach((id) => next.delete(id));
                return next;
            }
            visibleCategoryIds.forEach((id) => next.add(id));
            return next;
        });
    }, [visibleCategoryIds]);

    const handleSelectIds = useCallback((ids: Set<string>) => {
        setSelectedTableIds(new Set(ids));
    }, []);

    useEffect(() => {
        const categoryIds = new Set(categories.map((category) => category.id));
        setSelectedTableIds((current) => new Set([...current].filter((id) => categoryIds.has(id))));
    }, [categories]);

    const handleSort = useCallback((field: string) => {
        setSortState((current) => ({
            field,
            desc: current.field === field ? !current.desc : false,
        }));
    }, []);

    const columnsWithRenderers = useMemo((): ColumnDef<KnowledgeDecompositionCategory>[] => (
        columns.map((column) => {
            if (column.key === 'checkbox' || column.key === 'actions') {
                return column;
            }
            return {
                ...column,
                render: (category: KnowledgeDecompositionCategory) => {
                    switch (column.key) {
                        case 'name':
                            return <CategoryTitleCell category={category} onClick={() => selectCategory(category)} />;
                        case 'key':
                            return <span className={tableStyles.tableText} title={category.key}>{category.key}</span>;
                        case 'defaultFragmentType':
                            return <span className={tableStyles.tableTextMuted}>{category.defaultFragmentType || '-'}</span>;
                        case 'scopeType':
                            return <span className={tableStyles.tableTextMuted}>{shortScope(category)}</span>;
                        case 'enabled':
                            return (
                                <button
                                    className={category.enabled ? styles.statusOn : styles.statusOff}
                                    type="button"
                                    onClick={() => void handleToggleEnabled(category)}
                                >
                                    {category.enabled ? 'Включена' : 'Выключена'}
                                </button>
                            );
                        case 'sortOrder':
                            return <span className={`${tableStyles.tableText} ${tableStyles.tableNumeric}`}>{category.sortOrder}</span>;
                        case 'updatedAt':
                            return <span className={tableStyles.tableTextMuted}>{formatDate(category.updatedAt)}</span>;
                        default:
                            return null;
                    }
                },
            };
        })
    ), [columns, handleToggleEnabled, selectCategory]);

    const renderActions = useCallback((category: KnowledgeDecompositionCategory) => {
        const index = categories.findIndex((item) => item.id === category.id);
        const menuItems: RowActionItem[] = [
            {
                key: 'edit',
                label: 'Редактировать',
                icon: <Edit3 size={14} />,
                onClick: () => selectCategory(category),
            },
            {
                key: 'toggle',
                label: category.enabled ? 'Выключить' : 'Включить',
                icon: <CheckCircle size={14} />,
                onClick: () => void handleToggleEnabled(category),
            },
            { key: 'move-divider', label: '-', type: 'divider' },
            {
                key: 'move-up',
                label: 'Выше',
                icon: <ArrowUp size={14} />,
                disabled: index <= 0,
                onClick: () => void handleMove(category, -1),
            },
            {
                key: 'move-down',
                label: 'Ниже',
                icon: <ArrowDown size={14} />,
                disabled: index < 0 || index >= categories.length - 1,
                onClick: () => void handleMove(category, 1),
            },
            { key: 'delete-divider', label: '-', type: 'divider' },
            {
                key: 'delete',
                label: 'Удалить',
                icon: <Trash2 size={14} />,
                variant: 'danger',
                onClick: () => void handleDelete(category),
            },
        ];
        return <RowActionsMenu items={menuItems} />;
    }, [categories, handleDelete, handleMove, handleToggleEnabled, selectCategory]);

    const columnSettings = useMemo(() => ({
        allColumns: columns,
        onToggleVisibility: toggleColumnVisibility,
        onMoveColumn: moveColumn,
        onReset: resetSettings,
    }), [columns, moveColumn, resetSettings, toggleColumnVisibility]);

    const resetSearch = useCallback(() => {
        setSearchTerm('');
    }, []);

    const showEmptyState = !isLoading && areTableSettingsLoaded && filteredCategories.length === 0;
    const hasSearch = searchTerm.trim().length > 0;
    const emptyTitle = categories.length === 0 ? 'Нет категорий' : 'Ничего не найдено';
    const emptyText = categories.length === 0
        ? 'Создайте первую категорию декомпозиции'
        : 'Измените поисковый запрос или сбросьте поиск';
    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <Content className={sharedStyles.content}>
                    <div className={sharedStyles.contentInner}>
                        {error && (
                            <div className={styles.errorBanner} role="alert">
                                <AlertCircle size={18} />
                                <span>{error}</span>
                                <Button variant="outline" size="small" onClick={() => void loadCategories()}>
                                    Повторить
                                </Button>
                            </div>
                        )}

                        <DataTableToolbar
                            visible
                            className={styles.filterToolbar}
                            left={
                                <>
                                    <Button
                                        type="button"
                                        variant="secondary"
                                        iconOnly
                                        icon={<ArrowLeft size={16} />}
                                        onClick={() => navigate('/knowledge')}
                                        aria-label="Назад"
                                        title="Назад"
                                    />
                                    <Button type="button" variant="primary" icon={<Plus size={16} />} onClick={startCreate}>
                                        Создать
                                    </Button>
                                    <Button
                                        type="button"
                                        variant="secondary"
                                        icon={isLoading ? <Loader2 size={16} className={styles.spinner} /> : <RefreshCw size={16} />}
                                        onClick={() => void loadCategories()}
                                        disabled={isLoading}
                                    >
                                        Обновить
                                    </Button>
                                    <span className={styles.toolbarSummary}>
                                        {filteredCategories.length} из {categories.length}, {enabledCount} активных
                                    </span>
                                </>
                            }
                            right={
                                <SearchInput
                                    placeholder="Поиск категорий..."
                                    value={searchTerm}
                                    onChange={(event) => setSearchTerm(event.target.value)}
                                />
                            }
                        />

                        {!showEmptyState && (
                            isLoading || !areTableSettingsLoaded ? (
                                <div className={styles.loading}>
                                    <Loader2 size={18} className={styles.spinner} />
                                    <span>Загружаем категории</span>
                                </div>
                            ) : (
                                <div className={styles.tableWrapper}>
                                    <DataTable<KnowledgeDecompositionCategory>
                                        data={filteredCategories}
                                        columns={columnsWithRenderers}
                                        getItemId={getItemId}
                                        selectedIds={selectedTableIds}
                                        onSelectRow={handleSelectRow}
                                        onSelectIds={handleSelectIds}
                                        onSelectAll={handleSelectAll}
                                        isAllSelected={isAllSelected}
                                        isIndeterminate={isIndeterminate}
                                        sortState={sortState}
                                        onSort={handleSort}
                                        columnSettings={columnSettings}
                                        emptyMessage="Нет категорий"
                                        onRowClick={selectCategory}
                                        onEdit={selectCategory}
                                        renderActions={renderActions}
                                        detailingIds={selectedId ? new Set([selectedId]) : undefined}
                                    />
                                </div>
                            )
                        )}

                        {showEmptyState && (
                            <div className={styles.emptyState}>
                                <FileText size={48} className={styles.emptyIcon} />
                                <p className={styles.emptyTitle}>{emptyTitle}</p>
                                <p className={styles.emptyText}>{emptyText}</p>
                                {hasSearch && (
                                    <Button variant="outline" size="small" onClick={resetSearch}>
                                        <RotateCcw size={14} />
                                        Сбросить поиск
                                    </Button>
                                )}
                            </div>
                        )}
                    </div>
                </Content>
            </div>

            {isEditorOpen && (
                    <>
                        <div className={styles.drawerOverlay} onClick={() => setIsEditorOpen(false)} />
                        <aside
                            className={styles.formPane}
                            role="dialog"
                            aria-modal="true"
                            aria-labelledby="category-editor-title"
                        >
                            <div className={styles.drawerHeader}>
                                <div className={styles.drawerHeaderLeft}>
                                    <div className={styles.drawerIconBox}>
                                        <Edit3 size={20} strokeWidth={1.5} />
                                    </div>
                                    <div className={styles.drawerTitleRow}>
                                        <h2 id="category-editor-title" className={styles.drawerTitle}>
                                            {form.id ? 'Редактирование категории' : 'Новая категория'}
                                        </h2>
                                        <span className={styles.drawerCategory}>{form.key || 'KEY'}</span>
                                    </div>
                                </div>
                                <button className={styles.closeButton} type="button" onClick={() => setIsEditorOpen(false)} aria-label="Закрыть">
                                    <X size={20} />
                                </button>
                            </div>

                            <div className={`${styles.drawerBody} customScrollbar`}>
                                <section className={styles.assistantPanel}>
                                    <div className={styles.panelTitle}>
                                        <Sparkles size={17} />
                                        <strong>AI-помощник категорий</strong>
                                    </div>
                                    <label className={styles.fieldWide}>
                                        <span>Текст требования или цель улучшения</span>
                                        <textarea
                                            aria-label="Текст для AI-помощника"
                                            className={styles.smallTextarea}
                                            value={assistantText}
                                            placeholder="Например: Kafka topic payment.created содержит paymentId, status и retry policy..."
                                            onChange={(event) => setAssistantText(event.target.value)}
                                        />
                                    </label>
                                    <div className={styles.formActions}>
                                        <Button
                                            type="button"
                                            variant="secondary"
                                            icon={isSuggesting ? <Loader2 size={16} className={styles.spinner} /> : <Sparkles size={16} />}
                                            onClick={() => void handleSuggest()}
                                            disabled={isSuggesting}
                                        >
                                            Предложить улучшения
                                        </Button>
                                        {suggestion && (
                                            <Button type="button" variant="primary" icon={<CheckCircle size={16} />} onClick={applySuggestion}>
                                                Применить к форме
                                            </Button>
                                        )}
                                    </div>
                                    {suggestion && (
                                        <div className={styles.suggestionBox}>
                                            <strong>{suggestion.suggestion.key} - {suggestion.suggestion.name}</strong>
                                            {suggestion.rationale.map((item) => <span key={item}>{item}</span>)}
                                            {suggestion.warnings.map((item) => <span className={styles.warningText} key={item}>{item}</span>)}
                                            {suggestion.conflicts.map((conflict, index) => (
                                                <span className={styles.warningText} key={`${conflict.conflictType}-${index}`}>{conflict.message}</span>
                                            ))}
                                        </div>
                                    )}
                                </section>

                                <div className={styles.formGrid}>
                                    <label className={styles.field}>
                                        <span>Key</span>
                                        <input aria-label="Key" className={styles.input} value={form.key} onChange={(event) => setForm((current) => ({ ...current, key: event.target.value }))} />
                                        {renderFieldErrors('key')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Название</span>
                                        <input aria-label="Название" className={styles.input} value={form.name} onChange={(event) => setForm((current) => ({ ...current, name: event.target.value }))} />
                                        {renderFieldErrors('name')}
                                    </label>
                                    <label className={styles.fieldWide}>
                                        <span>Назначение</span>
                                        <textarea aria-label="Назначение" className={styles.smallTextarea} value={form.description} onChange={(event) => setForm((current) => ({ ...current, description: event.target.value }))} />
                                        {renderFieldErrors('description')}
                                    </label>
                                    <label className={styles.fieldWide}>
                                        <span>Правила формирования</span>
                                        <textarea aria-label="Правила формирования" className={styles.textarea} value={form.formationRules} onChange={(event) => setForm((current) => ({ ...current, formationRules: event.target.value }))} />
                                        {renderFieldErrors('formationRules')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Fragment type</span>
                                        <select aria-label="Fragment type" className={styles.input} value={form.defaultFragmentType} onChange={(event) => setForm((current) => ({ ...current, defaultFragmentType: event.target.value }))}>
                                            {selectableFragmentTypes.length === 0 && <option value="">Нет доступных типов</option>}
                                            {selectableFragmentTypes.map((type) => <option key={type} value={type}>{type}</option>)}
                                        </select>
                                        {renderFieldErrors('defaultFragmentType')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Requirement type</span>
                                        <select aria-label="Requirement type" className={styles.input} value={form.defaultRequirementType} onChange={(event) => setForm((current) => ({ ...current, defaultRequirementType: event.target.value }))}>
                                            {selectableRequirementTypes.map((type) => <option key={type || 'empty'} value={type}>{type || 'Не задан'}</option>)}
                                        </select>
                                        {renderFieldErrors('defaultRequirementType')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Приоритет</span>
                                        <select aria-label="Приоритет" className={styles.input} value={form.defaultPriority} onChange={(event) => setForm((current) => ({ ...current, defaultPriority: event.target.value }))}>
                                            {selectablePriorities.map((priority) => <option key={priority || 'empty'} value={priority}>{priority || 'Не задан'}</option>)}
                                        </select>
                                        {renderFieldErrors('defaultPriority')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Scope</span>
                                        <select aria-label="Scope" className={styles.input} value={form.scopeType} onChange={(event) => setForm((current) => ({ ...current, scopeType: event.target.value as KnowledgeDecompositionCategoryScope }))}>
                                            {scopeOptions.map((scope) => <option key={scope} value={scope}>{scope}</option>)}
                                        </select>
                                        {renderFieldErrors('scopeType')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Порядок</span>
                                        <input aria-label="Порядок" className={styles.input} type="number" value={form.sortOrder} onChange={(event) => setForm((current) => ({ ...current, sortOrder: Number(event.target.value) }))} />
                                        {renderFieldErrors('sortOrder')}
                                    </label>
                                    <label className={styles.checkbox}>
                                        <input type="checkbox" checked={form.enabled} onChange={(event) => setForm((current) => ({ ...current, enabled: event.target.checked }))} />
                                        <span>Активна</span>
                                    </label>
                                </div>

                                <div className={styles.simpleConfigGrid}>
                                    <label className={styles.field}>
                                        <span>Поля результата</span>
                                        <textarea
                                            aria-label="Поля результата"
                                            className={styles.jsonTextarea}
                                            value={form.outputTemplateFields}
                                            placeholder="method: HTTP-метод&#10;path: endpoint path&#10;response: контракт ответа"
                                            onChange={(event) => setForm((current) => ({ ...current, outputTemplateFields: event.target.value }))}
                                        />
                                        {renderFieldErrors('outputTemplateText')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Обязательные поля</span>
                                        <textarea
                                            aria-label="Обязательные поля"
                                            className={styles.jsonTextarea}
                                            value={form.validationRequiredAny}
                                            placeholder="method, path, request, response"
                                            onChange={(event) => setForm((current) => ({ ...current, validationRequiredAny: event.target.value }))}
                                        />
                                        {renderFieldErrors('validationRulesText')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Ключевые слова</span>
                                        <textarea
                                            aria-label="Ключевые слова"
                                            className={styles.jsonTextarea}
                                            value={form.matchingKeywords}
                                            placeholder="api, endpoint, request, response"
                                            onChange={(event) => setForm((current) => ({ ...current, matchingKeywords: event.target.value }))}
                                        />
                                        {renderFieldErrors('matchingHints')}
                                    </label>
                                    <label className={styles.field}>
                                        <span>Примеры</span>
                                        <textarea
                                            aria-label="Примеры"
                                            className={styles.jsonTextarea}
                                            value={form.examplesPlain}
                                            placeholder="Каждый пример с новой строки"
                                            onChange={(event) => setForm((current) => ({ ...current, examplesPlain: event.target.value }))}
                                        />
                                    </label>
                                </div>

                                <label className={styles.fieldWide}>
                                    <span>Паттерны сопоставления</span>
                                    <textarea
                                        aria-label="Паттерны сопоставления"
                                        className={styles.smallTextarea}
                                        value={form.matchingPatterns}
                                        placeholder="/api/v\\d+/.*, topic:\\s*[-\\w.]+"
                                            onChange={(event) => setForm((current) => ({ ...current, matchingPatterns: event.target.value }))}
                                    />
                                    {renderFieldErrors('matchingPatterns')}
                                </label>

                                <section className={styles.advancedJson}>
                                    <div className={styles.advancedJsonHeader}>Advanced JSON</div>
                                    <div className={styles.jsonGrid}>
                                        <label className={styles.field}>
                                            <span>Шаблон результата JSON</span>
                                            <textarea aria-label="Шаблон результата JSON" className={styles.jsonTextarea} value={form.outputTemplateText} onChange={(event) => setForm((current) => ({ ...current, outputTemplateText: event.target.value }))} />
                                            {renderFieldErrors('outputTemplateText')}
                                        </label>
                                        <label className={styles.field}>
                                            <span>Правила проверки JSON</span>
                                            <textarea aria-label="Правила проверки JSON" className={styles.jsonTextarea} value={form.validationRulesText} onChange={(event) => setForm((current) => ({ ...current, validationRulesText: event.target.value }))} />
                                            {renderFieldErrors('validationRulesText')}
                                        </label>
                                        <label className={styles.field}>
                                            <span>Подсказки сопоставления JSON</span>
                                            <textarea aria-label="Подсказки сопоставления JSON" className={styles.jsonTextarea} value={form.matchingHintsText} onChange={(event) => setForm((current) => ({ ...current, matchingHintsText: event.target.value }))} />
                                            {renderFieldErrors('matchingHintsText')}
                                        </label>
                                        <label className={styles.field}>
                                            <span>Примеры JSON</span>
                                            <textarea aria-label="Примеры JSON" className={styles.jsonTextarea} value={form.examplesText} onChange={(event) => setForm((current) => ({ ...current, examplesText: event.target.value }))} />
                                            {renderFieldErrors('examplesText')}
                                        </label>
                                    </div>
                                </section>

                                {conflictMessages.length > 0 && (
                                    <div className={styles.validationBox}>
                                        {conflictMessages.map((conflict, index) => (
                                            <span key={`${conflict.conflictType}-${conflict.value}-${index}`}>
                                                {conflict.message}
                                            </span>
                                        ))}
                                    </div>
                                )}

                                {validationMessages.length > 0 && (
                                    <div className={styles.validationBox}>
                                        {validationMessages.map((message) => <span key={message}>{message}</span>)}
                                    </div>
                                )}

                                {selectedId && (
                                    <section className={styles.versionPanel}>
                                        <div className={styles.panelTitle}>
                                            <History size={17} />
                                            <strong>История версий</strong>
                                            {isLoadingVersions && <Loader2 size={15} className={styles.spinner} />}
                                        </div>
                                        {snapshotVersions.length === 0 && !isLoadingVersions && (
                                            <span className={styles.mutedText}>Snapshot-версии появятся после запусков декомпозиции с этой категорией.</span>
                                        )}
                                        {snapshotVersions.map((version) => (
                                            <div className={styles.versionItem} key={version.versionId}>
                                                <div className={styles.versionHeader}>
                                                    <div>
                                                        <strong>{version.label}</strong>
                                                        <span>{formatDate(version.capturedAt)} - hash {version.specHash}</span>
                                                    </div>
                                                    <Button
                                                        type="button"
                                                        variant="secondary"
                                                        icon={isRollingBack ? <Loader2 size={16} className={styles.spinner} /> : <RotateCcw size={16} />}
                                                        onClick={() => void handleRollback(version)}
                                                        disabled={isRollingBack || !version.runId}
                                                    >
                                                        Откатить
                                                    </Button>
                                                </div>
                                                {version.diffFromCurrent.length > 0 ? (
                                                    <div className={styles.diffList}>
                                                        {version.diffFromCurrent.slice(0, 4).map((diff) => (
                                                            <span key={`${version.versionId}-${diff.field}`}>
                                                                {`${diff.field}: ${compactValue(diff.currentValue)} -> ${compactValue(diff.snapshotValue)}`}
                                                            </span>
                                                        ))}
                                                    </div>
                                                ) : (
                                                    <span className={styles.mutedText}>Отличий от текущей версии нет.</span>
                                                )}
                                            </div>
                                        ))}
                                    </section>
                                )}

                                <section className={styles.simulationPanel}>
                                    <div className={styles.formHeader}>
                                        <h2>Симуляция категории</h2>
                                        <span>{simulationResult?.categoryKey ?? 'пример текста'}</span>
                                    </div>
                                    <label className={styles.fieldWide}>
                                        <span>Фрагмент аналитики</span>
                                        <textarea
                                            aria-label="Фрагмент аналитики"
                                            className={styles.smallTextarea}
                                            value={simulationText}
                                            placeholder="POST /api/payments создает платеж и возвращает paymentId..."
                                            onChange={(event) => setSimulationText(event.target.value)}
                                        />
                                    </label>
                                    <div className={styles.formActions}>
                                        <Button
                                            type="button"
                                            variant="secondary"
                                            icon={isSimulating ? <Loader2 size={16} className={styles.spinner} /> : <CheckCircle size={16} />}
                                            onClick={() => void handleSimulate()}
                                            disabled={isSimulating}
                                        >
                                            Симулировать
                                        </Button>
                                    </div>
                                    {simulationResult && (
                                        <div className={styles.simulationResult}>
                                            <strong>{simulationResult.categoryName ?? simulationResult.categoryKey ?? 'Категория не выбрана'} · {Math.round((simulationResult.score ?? 0) * 100)}%</strong>
                                            <span>{simulationResult.reason}</span>
                                            <div className={styles.simulationTags}>
                                                {simulationResult.matchedKeywords.map((keyword) => <span key={`kw-${keyword}`}>kw: {keyword}</span>)}
                                                {simulationResult.matchedPatterns.map((pattern) => <span key={`pt-${pattern}`}>pattern: {pattern}</span>)}
                                                {simulationResult.missingRequiredFields.map((field) => <span key={`missing-${field}`}>нет: {field}</span>)}
                                            </div>
                                            {simulationResult.warnings.length > 0 && (
                                                <div className={styles.validationBox}>
                                                    {simulationResult.warnings.map((warning) => <span key={warning}>{warning}</span>)}
                                                </div>
                                            )}
                                            <pre className={styles.payloadPreview}>{JSON.stringify(simulationResult.extractedPayload, null, 2)}</pre>
                                        </div>
                                    )}
                                </section>
                            </div>

                            <div className={styles.drawerFooter}>
                                <Button type="button" variant="secondary" icon={isValidating ? <Loader2 size={16} className={styles.spinner} /> : <CheckCircle size={16} />} onClick={() => void handleValidate()} disabled={isValidating}>
                                    Проверить
                                </Button>
                                <Button type="button" variant="primary" icon={isSaving ? <Loader2 size={16} className={styles.spinner} /> : <Save size={16} />} onClick={() => void handleSave()} disabled={isSaving}>
                                    Сохранить
                                </Button>
                            </div>
                        </aside>
                    </>
                )}
        </div>
    );
};

export default KnowledgeDecompositionCategoriesPage;
