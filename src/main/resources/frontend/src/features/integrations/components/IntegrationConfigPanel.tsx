import React, { FC, useState, useEffect, useMemo } from 'react';
import { X, Loader2, Save, Trash2, CheckCircle2, Activity } from 'lucide-react';
import toast from 'react-hot-toast';
import { INTEGRATIONS_CONFIG, IntegrationTypeId } from '../IntegrationsConfig';
import { api, IntegrationDto } from '@/api';
import styles from './IntegrationConfigPanel.module.css';

interface IntegrationConfigPanelProps {
    isOpen: boolean;
    onClose: () => void;
    // Если передан ID - режим редактирования
    integrationId?: string | null;
    // Если передан Type - режим создания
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
    isActive: true
};

const AUTH_METHODS = [
    { id: 'API_KEY', label: 'API-ключ' },
    { id: 'OAUTH2', label: 'OAuth 2.0' },
    { id: 'BASIC', label: 'Логин/Пароль' },
    { id: 'NONE', label: 'Без авторизации' },
] as const;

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

    // Определяем конфигурацию UI на основе типа интеграции
    const configDef = useMemo(() =>
        INTEGRATIONS_CONFIG.find(c => c.id === formData.type),
    [formData.type]);

    const Icon = configDef?.icon;

    // Инициализация при открытии
    useEffect(() => {
        if (!isOpen) return;

        const init = async () => {
            setCustomParamsState({});

            if (integrationId) {
                // РЕЖИМ РЕДАКТИРОВАНИЯ
                setIsLoading(true);
                try {
                    const data = await api.getIntegrationById(integrationId);
                    setFormData(data);
                    try {
                        setCustomParamsState(JSON.parse(data.customParams || '{}'));
                    } catch {
                        setCustomParamsState({});
                    }
                } catch (e: any) {
                    toast.error(`Ошибка загрузки: ${e.message}`);
                    onClose();
                } finally {
                    setIsLoading(false);
                }
            } else if (initialType) {
                // РЕЖИМ СОЗДАНИЯ
                const def = INTEGRATIONS_CONFIG.find(c => c.id === initialType);
                if (def) {
                    setFormData({
                        ...INITIAL_DATA,
                        type: initialType,
                        name: `${def.name} Integration`,
                        description: def.description
                    });

                    // Дефолтные значения для custom полей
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

    // Синхронизация customParamsState -> formData.customParams
    useEffect(() => {
        setFormData(prev => ({
            ...prev,
            customParams: JSON.stringify(customParamsState)
        }));
    }, [customParamsState]);

    const handleChange = (field: keyof IntegrationDto, value: any) => {
        setFormData(prev => ({ ...prev, [field]: value }));
    };

    const handleCustomParamChange = (key: string, value: string) => {
        setCustomParamsState(prev => ({ ...prev, [key]: value }));
    };

    const handleSave = async () => {
        setIsSaving(true);
        try {
            await api.saveIntegration(formData);
            toast.success(integrationId ? 'Интеграция обновлена' : 'Интеграция создана');
            onSuccess();
            onClose();
        } catch (e: any) {
            toast.error(`Ошибка сохранения: ${e.message}`);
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
        if (!integrationId || !window.confirm('Удалить эту интеграцию?')) return;
        try {
            await api.deleteIntegration(integrationId);
            toast.success('Удалено');
            onSuccess();
            onClose();
        } catch (e: any) {
            toast.error(`Ошибка удаления: ${e.message}`);
        }
    };

    // Фильтрация специфических полей для текущей интеграции
    const specificFields = configDef?.fields.filter(f => f.dtoKey === 'custom') || [];

    if (!isOpen) return null;

    return (
        <>
            {/* Overlay */}
            <div className={`${styles.overlay} ${isOpen ? styles.visible : ''}`} onClick={onClose} />

            <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
                {/* Header */}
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

                {/* Body: Единая форма без вкладок */}
                <div className={`${styles.body} customScrollbar`}>
                    {isLoading ? (
                        <div className={styles.loadingState}><Loader2 className="animate-spin" size={32}/></div>
                    ) : (
                        <div className={styles.formContent}>

                            {/* 1. Общие параметры */}
                            <h4 className={styles.subTitle}>Общие параметры</h4>
                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Название</label>
                                <input
                                    className={styles.input}
                                    value={formData.name}
                                    onChange={(e) => handleChange('name', e.target.value)}
                                    placeholder="Например: Jira Prod"
                                />
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Базовый URL</label>
                                <input
                                    className={styles.input}
                                    value={formData.baseUrl}
                                    onChange={(e) => handleChange('baseUrl', e.target.value)}
                                    placeholder="https://api.example.com"
                                />
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Описание</label>
                                <textarea
                                    className={styles.textarea}
                                    rows={2}
                                    value={formData.description}
                                    onChange={(e) => handleChange('description', e.target.value)}
                                />
                            </div>

                            {/* 2. Аутентификация (Теперь выпадающий список) */}
                            <h4 className={styles.subTitle}>Аутентификация</h4>
                            <div className={styles.fieldGroup}>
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

                            {formData.authMethod !== 'NONE' && (
                                <div className={styles.credentialsBox}>
                                    <div className={styles.fieldGroup}>
                                        <label className={styles.label}>Логин / Email</label>
                                        <input
                                            className={styles.input}
                                            value={formData.username}
                                            onChange={(e) => handleChange('username', e.target.value)}
                                        />
                                    </div>
                                    <div className={styles.fieldGroup}>
                                        <label className={styles.label}>Токен / Пароль</label>
                                        <input
                                            type="password"
                                            className={styles.input}
                                            value={formData.token}
                                            onChange={(e) => handleChange('token', e.target.value)}
                                            placeholder={formData.token ? "********" : ""}
                                        />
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
                            )}

                            {/* 3. Специфические параметры (если есть) */}
                            {specificFields.length > 0 && (
                                <>
                                    <h4 className={styles.subTitle}>Параметры {configDef?.name}</h4>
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
                                </>
                            )}

                            {/* 4. Синхронизация и доступ */}
                            <h4 className={styles.subTitle}>Синхронизация и Доступ</h4>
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

                {/* Footer */}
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
