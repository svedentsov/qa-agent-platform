import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Copy, GitCompare, Loader2, Plus, Save, Trash2, Upload } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import type { KnowledgeDecompositionProfile, KnowledgeDecompositionProfileVersion } from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeDecompositionProfilesPage.module.css';

const formatConfig = (config?: Record<string, any> | null) => JSON.stringify(config ?? {}, null, 2);

const flatten = (value: Record<string, any>, prefix = ''): Record<string, string> => {
    return Object.entries(value ?? {}).reduce<Record<string, string>>((acc, [key, item]) => {
        const path = prefix ? `${prefix}.${key}` : key;
        if (item && typeof item === 'object' && !Array.isArray(item)) {
            Object.assign(acc, flatten(item, path));
        } else {
            acc[path] = JSON.stringify(item);
        }
        return acc;
    }, {});
};

const diffConfig = (left?: Record<string, any>, right?: Record<string, any>) => {
    const leftFlat = flatten(left ?? {});
    const rightFlat = flatten(right ?? {});
    const keys = Array.from(new Set([...Object.keys(leftFlat), ...Object.keys(rightFlat)])).sort();
    return keys
        .filter((key) => leftFlat[key] !== rightFlat[key])
        .map((key) => `${key}: ${leftFlat[key] ?? '…'} -> ${rightFlat[key] ?? '…'}`);
};

const PROFILE_STATUS_LABELS: Record<string, string> = {
    DRAFT: 'Черновик',
    ACTIVE: 'Активный',
    ARCHIVED: 'В архиве',
};

export const KnowledgeDecompositionProfilesPage: React.FC = () => {
    const [profiles, setProfiles] = useState<KnowledgeDecompositionProfile[]>([]);
    const [versions, setVersions] = useState<KnowledgeDecompositionProfileVersion[]>([]);
    const [selectedProfileId, setSelectedProfileId] = useState<string | null>(null);
    const [selectedVersionId, setSelectedVersionId] = useState<string | null>(null);
    const [name, setName] = useState('');
    const [description, setDescription] = useState('');
    const [domain, setDomain] = useState('');
    const [status, setStatus] = useState<'DRAFT' | 'ACTIVE' | 'ARCHIVED'>('DRAFT');
    const [configText, setConfigText] = useState(formatConfig({}));
    const [error, setError] = useState<string | null>(null);
    const [isLoading, setIsLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);

    const selectedProfile = useMemo(
        () => profiles.find((profile) => profile.id === selectedProfileId) ?? profiles[0] ?? null,
        [profiles, selectedProfileId],
    );
    const selectedVersion = useMemo(
        () => versions.find((version) => version.id === selectedVersionId) ?? versions[0] ?? null,
        [selectedVersionId, versions],
    );
    const profileTemplates = useMemo(
        () => profiles.filter((profile) => profile.publishedVersion?.config),
        [profiles],
    );
    const publishedConfig = selectedProfile?.publishedVersion?.config ?? {};
    const selectedConfig = selectedVersion?.config ?? {};
    const configDiff = useMemo(() => diffConfig(publishedConfig, selectedConfig), [publishedConfig, selectedConfig]);

    const loadProfiles = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const loaded = await knowledgeApi.getKnowledgeDecompositionProfiles();
            setProfiles(loaded);
            setSelectedProfileId((current) => current ?? loaded[0]?.id ?? null);
        } catch (loadError) {
            const message = loadError instanceof Error ? loadError.message : 'Не удалось загрузить профили';
            setError(message);
        } finally {
            setIsLoading(false);
        }
    }, []);

    const loadVersions = useCallback(async (profile: KnowledgeDecompositionProfile | null) => {
        if (!profile?.id) {
            setVersions([]);
            return;
        }
        const loaded = await knowledgeApi.getKnowledgeDecompositionProfileVersions(profile.id);
        setVersions(loaded);
        const activeVersion = loaded.find((version) => version.id === profile.publishedVersionId) ?? loaded[0] ?? null;
        setSelectedVersionId(activeVersion?.id ?? null);
        setConfigText(formatConfig(activeVersion?.config ?? profile.publishedVersion?.config ?? {}));
    }, []);

    useEffect(() => {
        void loadProfiles();
    }, [loadProfiles]);

    useEffect(() => {
        if (!selectedProfile) {
            return;
        }
        setName(selectedProfile.name);
        setDescription(selectedProfile.description ?? '');
        setDomain(selectedProfile.domain ?? '');
        setStatus(selectedProfile.status);
        void loadVersions(selectedProfile);
    }, [loadVersions, selectedProfile?.id]);

    const handleUpdateProfile = useCallback(async () => {
        if (!selectedProfile?.id) {
            return;
        }
        setIsSaving(true);
        setError(null);
        try {
            const updated = await knowledgeApi.updateKnowledgeDecompositionProfile(selectedProfile.id, {
                name,
                description,
                domain,
                status,
            });
            setProfiles((current) => current.map((profile) => profile.id === updated.id ? updated : profile));
            toast.success('Профиль обновлён');
        } catch (saveError) {
            const message = saveError instanceof Error ? saveError.message : 'Не удалось обновить профиль';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [description, domain, name, selectedProfile?.id, status]);

    const parsedConfig = useCallback(() => {
        try {
            return JSON.parse(configText) as Record<string, any>;
        } catch {
            throw new Error('JSON конфигурации не является валидным');
        }
    }, [configText]);

    const handleCreateVersion = useCallback(async (publish: boolean) => {
        if (!selectedProfile?.id) {
            return;
        }
        setIsSaving(true);
        setError(null);
        try {
            const updated = await knowledgeApi.createKnowledgeDecompositionProfileVersion(selectedProfile.id, {
                config: parsedConfig(),
                publish,
            });
            setProfiles((current) => current.map((profile) => profile.id === updated.id ? updated : profile));
            await loadVersions(updated);
            toast.success(publish ? 'Версия создана и опубликована' : 'Черновик версии создан');
        } catch (saveError) {
            const message = saveError instanceof Error ? saveError.message : 'Не удалось создать версию';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [loadVersions, parsedConfig, selectedProfile?.id]);

    const handlePublish = useCallback(async (versionId: string) => {
        if (!selectedProfile?.id) {
            return;
        }
        setIsSaving(true);
        setError(null);
        try {
            const updated = await knowledgeApi.publishKnowledgeDecompositionProfileVersion(selectedProfile.id, versionId);
            setProfiles((current) => current.map((profile) => profile.id === updated.id ? updated : profile));
            await loadVersions(updated);
            toast.success('Версия опубликована');
        } catch (publishError) {
            const message = publishError instanceof Error ? publishError.message : 'Не удалось опубликовать версию';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [loadVersions, selectedProfile?.id]);

    const handleClone = useCallback(async () => {
        if (!selectedProfile?.id) {
            return;
        }
        setIsSaving(true);
        setError(null);
        try {
            const clone = await knowledgeApi.cloneKnowledgeDecompositionProfile(selectedProfile.id, {
                name: `${selectedProfile.name} / Копия`,
                publish: false,
            });
            setProfiles((current) => [clone, ...current]);
            setSelectedProfileId(clone.id);
            toast.success('Профиль склонирован');
        } catch (cloneError) {
            const message = cloneError instanceof Error ? cloneError.message : 'Не удалось склонировать профиль';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [selectedProfile?.id, selectedProfile?.name]);

    const handleDeleteProfile = useCallback(async () => {
        if (!selectedProfile?.id) {
            return;
        }

        const confirmMessage = `Удалить профиль "${selectedProfile.name}"? Это действие нельзя отменить.`;
        if (!window.confirm(confirmMessage)) {
            return;
        }

        setIsSaving(true);
        setError(null);

        const deletedId = selectedProfile.id;
        const deletedName = selectedProfile.name;

        try {
            await knowledgeApi.deleteKnowledgeDecompositionProfile(deletedId);

            setProfiles((current) => {
                const remainingProfiles = current.filter((profile) => profile.id !== deletedId);
                const selectedIndex = current.findIndex((profile) => profile.id === deletedId);
                const nextProfileId = remainingProfiles.length === 0
                    ? null
                    : remainingProfiles[Math.min(selectedIndex, remainingProfiles.length - 1)]?.id ?? remainingProfiles[0]?.id ?? null;

                setSelectedProfileId(nextProfileId);

                if (nextProfileId === null) {
                    setVersions([]);
                    setName('');
                    setDescription('');
                    setDomain('');
                    setStatus('DRAFT');
                    setConfigText(formatConfig({}));
                }

                return remainingProfiles;
            });

            toast.success(`Профиль "${deletedName}" удалён`);
        } catch (deleteError) {
            const message = deleteError instanceof Error ? deleteError.message : 'Не удалось удалить профиль';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [selectedProfile?.id, selectedProfile?.name]);

    const handleCreateProfile = useCallback(async () => {
        setIsSaving(true);
        setError(null);
        try {
            const trimmedName = name.trim();
            if (!trimmedName) {
                throw new Error('Название профиля не может быть пустым');
            }
            const profile = await knowledgeApi.createKnowledgeDecompositionProfile({
                name: trimmedName,
                description,
                domain,
                config: parsedConfig(),
                publish: false,
            });
            setProfiles((current) => [profile, ...current]);
            setSelectedProfileId(profile.id);
            toast.success('Профиль создан');
        } catch (createError) {
            const message = createError instanceof Error ? createError.message : 'Не удалось создать профиль';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    }, [description, domain, name, parsedConfig]);

    return (
        <main className={styles.page}>
            <div className={styles.header}>
                <div>
                    <h1>Профили декомпозиции</h1>
                    <p>Версии, шаблоны, публикацию и сравнение конфигураций профилей декомпозиции.</p>
                </div>
                <div className={styles.toolbar}>
                    <Button icon={<Plus size={16} />} onClick={() => void handleCreateProfile()} disabled={isSaving}>Создать</Button>
                    <Button variant="secondary" icon={<Copy size={16} />} onClick={() => void handleClone()} disabled={!selectedProfile || isSaving}>Клонировать</Button>
                    <Button
                        variant="secondary"
                        icon={<Trash2 size={16} />}
                        onClick={() => void handleDeleteProfile()}
                        disabled={!selectedProfile || isSaving}
                    >
                        Удалить
                    </Button>
                </div>
            </div>

            {error && <div className={styles.error}>{error}</div>}

            <div className={styles.layout}>
                <section className={styles.panel}>
                    <h2>Профили {isLoading && <Loader2 size={14} />}</h2>
                    <div className={styles.list}>
                        {profiles.map((profile) => (
                            <button
                                key={profile.id}
                                className={`${styles.listButton} ${profile.id === selectedProfile?.id ? styles.listButtonActive : ''}`}
                                type="button"
                                onClick={() => setSelectedProfileId(profile.id)}
                            >
                                <strong>{profile.name}</strong>
                                <span className={styles.meta}>{profile.domain ?? 'Без домена'} · {PROFILE_STATUS_LABELS[profile.status] ?? profile.status}</span>
                                <span className={styles.meta}>v{profile.publishedVersion?.version ?? '-'} · {profile.updatedAt ?? profile.createdAt}</span>
                            </button>
                        ))}
                    </div>
                </section>

                <section className={styles.panel}>
                    <h2>Детали профиля</h2>
                    <div className={styles.formGrid}>
                        <label className={styles.field}>
                            <span>Название</span>
                            <input className={styles.input} value={name} onChange={(event) => setName(event.target.value)} />
                        </label>
                        <label className={styles.field}>
                            <span>Домен</span>
                            <input className={styles.input} value={domain} onChange={(event) => setDomain(event.target.value)} />
                        </label>
                        <label className={styles.field}>
                            <span>Статус</span>
                            <select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value as any)}>
                                <option value="DRAFT">Черновик</option>
                                <option value="ACTIVE">Активный</option>
                                <option value="ARCHIVED">В архиве</option>
                            </select>
                        </label>
                        <label className={styles.field}>
                            <span>Описание</span>
                            <input className={styles.input} value={description} onChange={(event) => setDescription(event.target.value)} />
                        </label>
                    </div>
                    <div className={styles.toolbar}>
                        <Button icon={<Save size={16} />} onClick={() => void handleUpdateProfile()} disabled={!selectedProfile || isSaving}>Сохранить профиль</Button>
                    </div>

                    <h3>Шаблоны</h3>
                    <div className={styles.toolbar}>
                        {profileTemplates.map((template) => (
                            <Button
                                key={template.id}
                                variant="secondary"
                                aria-label={`Применить шаблон ${template.name}`}
                                onClick={() => setConfigText(formatConfig(template.publishedVersion?.config))}
                            >
                                {template.name}
                            </Button>
                        ))}
                    </div>
                    <label className={styles.field}>
                        <span>Конфигурация выбранной версии</span>
                        <textarea className={styles.textarea} value={configText} onChange={(event) => setConfigText(event.target.value)} />
                    </label>
                    <div className={styles.toolbar}>
                        <Button variant="secondary" icon={<GitCompare size={16} />} onClick={() => void handleCreateVersion(false)} disabled={!selectedProfile || isSaving}>Создать черновик</Button>
                        <Button icon={<Upload size={16} />} onClick={() => void handleCreateVersion(true)} disabled={!selectedProfile || isSaving}>Создать и опубликовать</Button>
                    </div>

                    <h3>Версии</h3>
                    <div className={styles.versionGrid}>
                        {versions.map((version) => (
                            <button
                                key={version.id}
                                className={`${styles.listButton} ${version.id === selectedVersion?.id ? styles.listButtonActive : ''}`}
                                type="button"
                                onClick={() => {
                                    setSelectedVersionId(version.id);
                                    setConfigText(JSON.stringify(version.config, null, 2));
                                }}
                            >
                                <strong>v{version.version}</strong>
                                <span className={styles.meta}>{PROFILE_STATUS_LABELS[version.status] ?? version.status} · {version.createdBy ?? 'Система'}</span>
                                {version.id !== selectedProfile?.publishedVersionId && (
                                    <span className={styles.meta}>Не опубликовано</span>
                                )}
                            </button>
                        ))}
                    </div>
                    {selectedVersion && selectedVersion.id !== selectedProfile?.publishedVersionId && (
                        <Button variant="secondary" onClick={() => void handlePublish(selectedVersion.id)} disabled={isSaving}>Опубликовать выбранную версию</Button>
                    )}

                    <h3>Сравнение с опубликованной версией</h3>
                    <pre className={styles.pre}>{configDiff.length ? configDiff.join('\n') : 'Изменений нет'}</pre>
                </section>
            </div>
        </main>
    );
};

export default KnowledgeDecompositionProfilesPage;
