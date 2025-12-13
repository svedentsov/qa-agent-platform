import React, { FC, useState, useEffect, useMemo } from 'react';
import { Trash2, CheckCircle2, Loader2, Save, ArrowLeft, Globe, Key, Database, Settings, Shield } from 'lucide-react';
import toast from 'react-hot-toast';
import { useThemeStore } from '../../state/useThemeStore';
import { useRouter } from '../../hooks/useRouter';
import { api, IntegrationDto } from '../../api';
import { INTEGRATIONS_CONFIG, IntegrationDef } from './IntegrationsConfig';
import styles from './AddIntegrationPage.module.css';

interface AddIntegrationPageProps {
    integrationId?: string | null;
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
    syncStartDate: '2022-01-01',
    customParams: '{}',
    accessRoles: 'Все сотрудники',
    isActive: true
};

const AUTH_METHODS = [
    { id: 'API_KEY', label: 'API-ключ' },
    { id: 'OAUTH2', label: 'OAuth 2.0' },
    { id: 'BASIC', label: 'Имя пользователя/Пароль' },
    { id: 'NONE', label: 'Без аутентификации' },
] as const;

export const AddIntegrationPage: FC<AddIntegrationPageProps> = ({ integrationId }) => {
    const { navigate } = useRouter();
    const contentLayout = useThemeStore(state => state.contentLayout);
    const [formData, setFormData] = useState<IntegrationDto>(INITIAL_DATA);
    const [customParamsState, setCustomParamsState] = useState<Record<string, string>>({});
    const [isChecking, setIsChecking] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [isLoading, setIsLoading] = useState(!!integrationId);

    // Получаем конфиг для текущего типа интеграции
    const currentConfigDef = useMemo(() =>
        INTEGRATIONS_CONFIG.find(c => c.id === formData.type),
    [formData.type]);

    useEffect(() => {
        const initForm = async () => {
            if (integrationId) {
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
                } finally {
                    setIsLoading(false);
                }
            } else {
                const params = new URLSearchParams(window.location.search);
                const typeParam = params.get('type');
                if (typeParam) {
                    const conf = INTEGRATIONS_CONFIG.find(c => c.id === typeParam);
                    if (conf) {
                        setFormData(prev => ({
                            ...prev,
                            type: typeParam,
                            name: conf.name,
                            description: conf.description
                        }));

                        // Инициализация дефолтных значений для custom полей
                        const defaults: Record<string, string> = {};
                        conf.fields.forEach(f => {
                            if (f.dtoKey === 'custom' && f.defaultValue) {
                                defaults[f.id] = f.defaultValue;
                            }
                        });
                        setCustomParamsState(defaults);
                    }
                }
                setIsLoading(false);
            }
        };
        initForm();
    }, [integrationId, navigate]);

    // Синхронизация customParamsState с JSON строкой в formData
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
            toast.success(integrationId ? 'Интеграция сохранена' : 'Интеграция создана');
            navigate('/integrations');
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
            toast.success('Соединение установлено успешно', { icon: <CheckCircle2 color="hsl(142.1 76.2% 36.3%)" /> });
        } catch (e) {
            toast.error('Ошибка соединения. Проверьте URL и учетные данные.');
        } finally {
            setIsChecking(false);
        }
    };

    const handleDelete = async () => {
        if (!integrationId || !window.confirm('Вы уверены, что хотите удалить эту интеграцию?')) return;
        try {
            await api.deleteIntegration(integrationId);
            toast.success('Интеграция удалена');
            navigate('/integrations');
        } catch (e: any) {
            toast.error(`Ошибка удаления: ${e.message}`);
        }
    };

    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''}`;

    if (isLoading) return <div className={styles.loading}><Loader2 className="animate-spin" size={32} /></div>;

    // Фильтруем поля для секции "Специфические параметры"
    const specificFields = currentConfigDef?.fields.filter(f => f.dtoKey === 'custom') || [];

    return (
        <div className={containerClass}>
            <div className={styles.header}>
                <div className={styles.breadcrumbs}>
                    <span onClick={() => navigate('/integrations')}>ИНТЕГРАЦИИ</span>
                    {' / '}
                    <strong>{formData.name}</strong>
                </div>
                <h1 className={styles.title}>Управление интеграциями</h1>
            </div>

            <div className={styles.form}>

                {/* --- 1. ОБЩИЕ ПАРАМЕТРЫ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>1. Общие параметры</div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Название интеграции</label>
                        <input
                            className={styles.input}
                            value={formData.name}
                            onChange={(e) => handleChange('name', e.target.value)}
                        />
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Тип интеграции</label>
                        <select
                            className={styles.select}
                            value={formData.type}
                            onChange={(e) => handleChange('type', e.target.value)}
                        >
                            {INTEGRATIONS_CONFIG.map(conf => (
                                <option key={conf.id} value={conf.id}>{conf.name}</option>
                            ))}
                        </select>
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>URL базового сервиса</label>
                        <input
                            className={styles.input}
                            value={formData.baseUrl}
                            onChange={(e) => handleChange('baseUrl', e.target.value)}
                        />
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Описание</label>
                        <textarea
                            className={styles.textarea}
                            value={formData.description}
                            onChange={(e) => handleChange('description', e.target.value)}
                            rows={3}
                        />
                    </div>
                </div>

                {/* --- 2. АУТЕНТИФИКАЦИЯ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>2. Аутентификация</div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Метод аутентификации</label>
                        <div className={styles.authToggleGroup}>
                            {AUTH_METHODS.map(method => (
                                <button
                                    key={method.id}
                                    className={`${styles.authButton} ${formData.authMethod === method.id ? styles.active : ''}`}
                                    onClick={() => handleChange('authMethod', method.id)}
                                >
                                    {formData.authMethod === method.id && <CheckCircle2 size={14} style={{marginRight:'0.5rem'}} />}
                                    {method.label}
                                </button>
                            ))}
                        </div>
                    </div>

                    {formData.authMethod !== 'NONE' && (
                        <div className={styles.gridRow}>
                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Имя пользователя</label>
                                <input
                                    className={styles.input}
                                    value={formData.username}
                                    onChange={(e) => handleChange('username', e.target.value)}
                                />
                            </div>
                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>Пароль / API Токен</label>
                                <input
                                    className={styles.input}
                                    type="password"
                                    value={formData.token}
                                    onChange={(e) => handleChange('token', e.target.value)}
                                    placeholder={formData.token ? "••••••••" : ""}
                                />
                            </div>
                        </div>
                    )}
                </div>

                {/* --- 3. СИНХРОНИЗАЦИЯ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>3. Синхронизация данных</div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Частота синхронизации</label>
                        <select
                            className={styles.select}
                            value={formData.syncFrequency}
                            onChange={(e) => handleChange('syncFrequency', e.target.value)}
                        >
                            <option value="Ежедневно">Ежедневно</option>
                            <option value="Ежечасно">Ежечасно</option>
                            <option value="Еженедельно">Еженедельно</option>
                            <option value="Ручной запуск">Ручной запуск</option>
                        </select>
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Максимальное количество артефактов</label>
                        <input
                            type="number"
                            className={styles.input}
                            value={formData.maxArtifacts}
                            onChange={(e) => handleChange('maxArtifacts', Number(e.target.value))}
                        />
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Дата начала синхронизации</label>
                        <input
                            type="date"
                            className={styles.input}
                            value={formData.syncStartDate}
                            onChange={(e) => handleChange('syncStartDate', e.target.value)}
                        />
                    </div>
                </div>

                {/* --- 4. СПЕЦИФИЧЕСКИЕ ПАРАМЕТРЫ --- */}
                {specificFields.length > 0 ? (
                    <div className={styles.sectionGroup}>
                        <div className={styles.sectionTitle}>4. Специфические параметры (для {currentConfigDef?.name})</div>
                        {specificFields.map(field => (
                            <div key={field.id} className={styles.fieldGroup}>
                                <label className={styles.label}>{field.label}</label>
                                <input
                                    className={styles.input}
                                    value={customParamsState[field.id] || ''}
                                    onChange={(e) => handleCustomParamChange(field.id, e.target.value)}
                                    placeholder={field.placeholder}
                                />
                                {field.description && (
                                    <p className={styles.helperText} style={{marginTop: '0.25rem', fontSize:'0.8rem', opacity: 0.7}}>
                                        {field.description}
                                    </p>
                                )}
                            </div>
                        ))}
                    </div>
                ) : (
                     <div className={styles.sectionGroup}>
                        <div className={styles.sectionTitle}>4. Специфические параметры</div>
                         <div className={styles.fieldGroup}>
                            <label className={styles.label}>JSON КОНФИГУРАЦИЯ</label>
                            <textarea
                                className={styles.textarea}
                                value={formData.customParams}
                                onChange={(e) => handleChange('customParams', e.target.value)}
                                rows={3}
                                style={{fontFamily: 'monospace'}}
                            />
                        </div>
                    </div>
                )}

                {/* --- 5. ДОСТУП --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>5. Управление доступом</div>
                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>Ограничение доступа к данным</label>
                        <input
                            className={styles.input}
                            value={formData.accessRoles}
                            onChange={(e) => handleChange('accessRoles', e.target.value)}
                            placeholder="Например: Все сотрудники, Отдел разработки"
                        />
                    </div>
                </div>

                {/* Footer Buttons */}
                <div className={styles.footer} style={{marginTop: '2rem'}}>
                     <button
                        className={styles.deleteButton}
                        onClick={handleDelete}
                        style={{backgroundColor:'hsl(var(--destructive))', color:'white', width: 'auto', padding: '0.75rem 1.5rem'}}
                    >
                        Удалить интеграцию
                    </button>

                    <div className={styles.rightActions}>
                        <button className={styles.checkButton} onClick={handleCheckConnection} style={{marginRight: '1rem'}}>
                            {isChecking ? 'Проверка...' : 'Проверить соединение'}
                        </button>
                        <button className={styles.submitButton} onClick={handleSave} disabled={isSaving}>
                            {isSaving ? 'Сохранение...' : 'Сохранить изменения'}
                        </button>
                    </div>
                </div>

            </div>
        </div>
    );
};
