import React, { FC, useState, useEffect, useMemo } from 'react';
import { X, Loader2, Save, Trash2, CheckCircle2, Activity } from 'lucide-react';
import toast from 'react-hot-toast';
import { INTEGRATIONS_CONFIG, IntegrationTypeId } from '../IntegrationsConfig';
import { integrationErrorMessage, parseIntegrationCustomParams } from '../integrationFormUtils';
import { api, IntegrationDto } from '@/api';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './IntegrationConfigPanel.module.css';

interface IntegrationConfigPanelProps {
    isOpen: boolean;
    onClose: () => void;
    integrationId?: string | null;
    initialType?: IntegrationTypeId | null;
    onSuccess: () => void;
}

const INITIAL_DATA: IntegrationDto = {
    name: '',
    type: 'JIRA',
    baseUrl: '',
    description: '',
    authMethod: 'API_KEY',
    username: '',
    token: '',
    syncFrequency: 'Ежедневно',
    maxArtifacts: 5000,
    syncStartDate: new Date().toISOString().split('T')[0],
    customParams: '{}',
    accessRoles: 'Все сотрудники',
    preserveToken: false,
    isActive: true
};

const AUTH_METHODS = [
    { id: 'API_KEY', label: 'API-ключ' },
    { id: 'OAUTH2', label: 'OAuth 2.0' },
    { id: 'BASIC', label: 'Логин/Пароль' },
    { id: 'NONE', label: 'Без авторизации' },
] as const;

type ValidationErrors = Partial<Record<'name' | 'baseUrl' | 'username' | 'token', string>>;

export const IntegrationConfigPanel: FC<IntegrationConfigPanelProps> = ({
    integrationId,
    initialType,
    isOpen,
    onClose,
    onSuccess
}) => {
    const [formData, setFormData] = useState<IntegrationDto>(INITIAL_DATA);
    const [customParamsState, setCustomParamsState] = useState<Record<string, string>>({});

    const [isLoading, setIsLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [isChecking, setIsChecking] = useState(false);
    const [validationErrors, setValidationErrors] = useState<ValidationErrors>({});

    const configDef = useMemo(() =>
        INTEGRATIONS_CONFIG.find(c => c.id === formData.type),
    [formData.type]);

    const integrationNeedsUser = useMemo(
        () => configDef?.fields.some(f => f.dtoKey === 'username') ?? false,
        [configDef]
    );

    const showUsername = formData.authMethod === 'BASIC' || integrationNeedsUser;
    const userLabel = formData.authMethod === 'BASIC' ? 'Логин' : 'ID / Email';
    const tokenLabel = formData.authMethod === 'BASIC'
        ? 'Пароль'
        : (formData.authMethod === 'OAUTH2' ? 'Access Token' : 'API-ключ');

    const Icon = configDef?.icon;

    useEffect(() => {
        if (!isOpen) return;

        const init = async () => {
            setFormData(INITIAL_DATA);
            setCustomParamsState({});
            setValidationErrors({});

            if (integrationId) {
                setIsLoading(true);
                try {
                    const data = await api.getIntegrationById(integrationId);
                    setFormData(data);
                    setCustomParamsState(parseIntegrationCustomParams(data.customParams));
                } catch (error) {
                    toast.error(`Ошибка загрузки: ${integrationErrorMessage(error)}`);
                    onClose();
                } finally {
                    setIsLoading(false);
                }
            } else if (initialType) {
                const def = INTEGRATIONS_CONFIG.find(c => c.id === initialType);
                if (def) {
                    setFormData({
                        ...INITIAL_DATA,
                        type: initialType,
                        name: `${def.name} Integration`,
                        description: def.description
                    });

                    const defaults: Record<string, string> = {};
                    def.fields.forEach(f => {
                        if (f.dtoKey === 'custom' && f.defaultValue) {
                            defaults[f.id] = f.defaultValue;
                        }
                    });
                    setCustomParamsState(defaults);
                }
            }
        };

        init();
    }, [isOpen, integrationId, initialType]);

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape' && isOpen) {
                onClose();
            }
        };
        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
            return () => {
                document.removeEventListener('keydown', handleKeyDown);
            };
        }
    }, [isOpen, onClose]);

    useEffect(() => {
        setFormData(prev => ({
            ...prev,
            customParams: JSON.stringify(customParamsState)
        }));
    }, [customParamsState]);

    const handleChange = <K extends keyof IntegrationDto>(field: K, value: IntegrationDto[K]) => {
        setFormData(prev => field === 'token'
            ? { ...prev, token: String(value), preserveToken: false }
            : { ...prev, [field]: value });
        if (field in validationErrors) {
            setValidationErrors(prev => {
                const next = { ...prev };
                delete next[field as keyof ValidationErrors];
                return next;
            });
        }
    };

    const handleCustomParamChange = (key: string, value: string) => {
        setCustomParamsState(prev => ({ ...prev, [key]: value }));
    };

    const validateForm = (): ValidationErrors => {
        const errors: ValidationErrors = {};

        if (!formData.name.trim()) {
            errors.name = 'Укажите название интеграции.';
        }

        if (!formData.baseUrl.trim()) {
            errors.baseUrl = 'Укажите базовый URL.';
        }

        if (formData.authMethod !== 'NONE') {
            if (showUsername && !formData.username?.trim()) {
                errors.username = `Укажите ${userLabel.toLowerCase()}.`;
            }

            if (!formData.preserveToken && !formData.token?.trim()) {
                errors.token = `Укажите ${tokenLabel.toLowerCase()}.`;
            }
        }

        return errors;
    };

    const handleSave = async () => {
        const errors = validateForm();
        if (Object.keys(errors).length > 0) {
            setValidationErrors(errors);
            return;
        }

        setIsSaving(true);
        try {
            await api.saveIntegration(formData);
            toast.success(integrationId ? 'Интеграция обновлена' : 'Интеграция создана');
            onSuccess();
            onClose();
        } catch (error) {
            toast.error(`Ошибка сохранения: ${integrationErrorMessage(error)}`);
        } finally {
            setIsSaving(false);
        }
    };

    const handleCheckConnection = async () => {
        setIsChecking(true);
        try {
            await api.checkIntegrationConnection(formData);
            toast.success('Соединение успешно!', { icon: <CheckCircle2 color="hsl(142.1 76.2% 36.3%)" /> });
        } catch (e) {
            toast.error('Ошибка соединения. Проверьте настройки.');
        } finally {
            setIsChecking(false);
        }
    };

    const handleDelete = async () => {
        if (!integrationId || !await confirmAction('Удалить эту интеграцию?')) return;
        try {
            await api.deleteIntegration(integrationId);
            toast.success('Удалено');
            onSuccess();
            onClose();
        } catch (error) {
            toast.error(`Ошибка удаления: ${integrationErrorMessage(error)}`);
        }
    };

    const specificFields = configDef?.fields.filter(f => f.dtoKey === 'custom') || [];

    const renderAuthFields = () => {
        const method = formData.authMethod;
        if (method === 'NONE') return null;

        return (
            <div className={styles.credentialsBox}>
                {showUsername && (
                    <div className={styles.fieldGroup}>
                        <label className={styles.label} htmlFor="integration-username">{userLabel}</label>
                        <input
                            id="integration-username"
                            className={styles.input}
                            value={formData.username}
                            onChange={(e) => handleChange('username', e.target.value)}
                            autoComplete="off"
                            required
                            aria-invalid={!!validationErrors.username}
                            aria-describedby={validationErrors.username ? 'integration-username-error' : undefined}
                        />
                        {validationErrors.username && (
                            <p className={styles.fieldError} id="integration-username-error">{validationErrors.username}</p>
                        )}
                    </div>
                )}
                <div className={styles.fieldGroup}>
                    <label className={styles.label} htmlFor="integration-token">{tokenLabel}</label>
                    <input
                        id="integration-token"
                        type="password"
                        className={styles.input}
                        value={formData.token}
                        onChange={(e) => handleChange('token', e.target.value)}
                        placeholder={formData.preserveToken ? 'Сохранённый секрет не изменится' : ''}
                        autoComplete="new-password"
                        required
                        aria-invalid={!!validationErrors.token}
                        aria-describedby={validationErrors.token ? 'integration-token-error' : undefined}
                    />
                    {validationErrors.token && (
                        <p className={styles.fieldError} id="integration-token-error">{validationErrors.token}</p>
                    )}
                </div>
                <button
                    className={styles.checkBtn}
                    onClick={handleCheckConnection}
                    disabled={isChecking || !formData.baseUrl}
                >
                    {isChecking ? <Loader2 size={14} className="animate-spin"/> : <Activity size={14}/>}
                    Проверить соединение
                </button>
            </div>
        );
    };

    return (
        <>
            <div className={`${styles.overlay} ${isOpen ? styles.visible : ''}`} onClick={onClose} />

            <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
                <div className={styles.header}>
                    <div className={styles.headerLeft}>
                        <div className={styles.iconBox}>
                            {Icon && <Icon size={24} strokeWidth={1.5} />}
                        </div>
                        <div className={styles.titleRow}>
                            <h3 className={styles.title}>
                                {integrationId ? 'Редактирование' : 'Новая интеграция'}
                            </h3>
                            <span className={styles.category}>{configDef?.name || formData.type}</span>
                        </div>
                    </div>
                    <div style={{display: 'flex', gap: '0.5rem'}}>
                        {integrationId && (
                            <button className={styles.iconActionBtn} onClick={handleDelete} title="Удалить">
                                <Trash2 size={18} />
                            </button>
                        )}
                        <button className={styles.closeButton} onClick={onClose}>
                            <X size={20} />
                        </button>
                    </div>
                </div>

                <div className={`${styles.body} customScrollbar`}>
                    {isLoading ? (
                        <div className={styles.loadingState}><Loader2 className="animate-spin" size={32}/></div>
                    ) : (
                        <div className={styles.formContent}>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label} htmlFor="integration-name">Название</label>
                                <input
                                    id="integration-name"
                                    className={styles.input}
                                    value={formData.name}
                                    onChange={(e) => handleChange('name', e.target.value)}
                                    placeholder="Например: Jira Prod"
                                    required
                                    aria-invalid={!!validationErrors.name}
                                    aria-describedby={validationErrors.name ? 'integration-name-error' : undefined}
                                />
                                {validationErrors.name && (
                                    <p className={styles.fieldError} id="integration-name-error">{validationErrors.name}</p>
                                )}
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label} htmlFor="integration-base-url">Базовый URL</label>
                                <input
                                    id="integration-base-url"
                                    className={styles.input}
                                    value={formData.baseUrl}
                                    onChange={(e) => handleChange('baseUrl', e.target.value)}
                                    placeholder="https://api.example.com"
                                    required
                                    aria-invalid={!!validationErrors.baseUrl}
                                    aria-describedby={validationErrors.baseUrl ? 'integration-base-url-error' : undefined}
                                />
                                {validationErrors.baseUrl && (
                                    <p className={styles.fieldError} id="integration-base-url-error">{validationErrors.baseUrl}</p>
                                )}
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Описание</label>
                                <input
                                    className={styles.input}
                                    value={formData.description}
                                    onChange={(e) => handleChange('description', e.target.value)}
                                    placeholder="Краткое описание"
                                />
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Метод аутентификации</label>
                                <select
                                    className={styles.select}
                                    value={formData.authMethod}
                                    onChange={(e) => handleChange('authMethod', e.target.value)}
                                >
                                    {AUTH_METHODS.map(m => (
                                        <option key={m.id} value={m.id}>
                                            {m.label}
                                        </option>
                                    ))}
                                </select>
                            </div>

                            {renderAuthFields()}

                            {specificFields.map(field => (
                                <div key={field.id} className={styles.fieldGroup}>
                                    <label className={styles.label}>{field.label}</label>
                                    <input
                                        className={styles.input}
                                        value={customParamsState[field.id] || ''}
                                        onChange={(e) => handleCustomParamChange(field.id, e.target.value)}
                                        placeholder={field.placeholder}
                                    />
                                    {field.description && <p className={styles.helperText} style={{marginTop:'0.25rem', opacity:0.7}}>{field.description}</p>}
                                </div>
                            ))}

                            <div className={styles.row}>
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Частота</label>
                                    <select
                                        className={styles.select}
                                        value={formData.syncFrequency}
                                        onChange={(e) => handleChange('syncFrequency', e.target.value)}
                                    >
                                        <option>Ежедневно</option>
                                        <option>Ежечасно</option>
                                        <option>Еженедельно</option>
                                        <option>Вручную</option>
                                    </select>
                                </div>
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Лимит объектов</label>
                                    <input
                                        type="number"
                                        className={styles.input}
                                        value={formData.maxArtifacts}
                                        onChange={(e) => handleChange('maxArtifacts', Number(e.target.value))}
                                    />
                                </div>
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Доступ (Роли)</label>
                                <input
                                    className={styles.input}
                                    value={formData.accessRoles}
                                    onChange={(e) => handleChange('accessRoles', e.target.value)}
                                    placeholder="Например: ROLE_ADMIN, ROLE_DEV"
                                />
                            </div>

                            {specificFields.length === 0 && formData.type === 'CUSTOM' && (
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>JSON Конфигурация</label>
                                    <textarea
                                        className={styles.textarea}
                                        rows={4}
                                        value={formData.customParams}
                                        onChange={(e) => handleChange('customParams', e.target.value)}
                                        style={{fontFamily: 'monospace'}}
                                    />
                                </div>
                            )}
                        </div>
                    )}
                </div>

                <div className={styles.footer}>
                    <button
                        className={styles.submitButton}
                        onClick={handleSave}
                        disabled={isSaving || isLoading}
                    >
                        {isSaving ? <Loader2 className="animate-spin" size={18} /> : <Save size={18} />}
                        {integrationId ? 'Сохранить изменения' : 'Подключить'}
                    </button>
                </div>
            </div>
        </>
    );
};
