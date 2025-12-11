import React, { FC, useState, useEffect } from 'react';
import { Trash2, CheckCircle2, Loader2, Save, ArrowLeft, Globe, Key, Database, Settings, Shield } from 'lucide-react';
import toast from 'react-hot-toast';
import { useThemeStore } from '../../state/useThemeStore';
import { useRouter } from '../../hooks/useRouter';
import { api, IntegrationDto } from '../../api';
import styles from './AddIntegrationPage.module.css';

interface AddIntegrationPageProps {
    integrationId?: string | null;
}

const INITIAL_DATA: IntegrationDto = {
    name: 'New Integration',
    type: 'JIRA',
    baseUrl: '',
    description: '',
    authMethod: 'API_KEY',
    username: '',
    token: '',
    syncFrequency: '0 0 * * * *',
    maxArtifacts: 1000,
    syncStartDate: new Date().toISOString().split('T')[0],
    customParams: '{}',
    accessRoles: 'ROLE_ADMIN',
    isActive: true
};

const AUTH_METHODS = [
    { id: 'API_KEY', label: 'API-ключ' },
    { id: 'OAUTH2', label: 'OAuth 2.0' },
    { id: 'BASIC', label: 'Логин/Пароль' },
    { id: 'NONE', label: 'Без аутентификации' },
] as const;

export const AddIntegrationPage: FC<AddIntegrationPageProps> = ({ integrationId }) => {
    const { navigate } = useRouter();
    const contentLayout = useThemeStore(state => state.contentLayout);
    const [formData, setFormData] = useState<IntegrationDto>(INITIAL_DATA);
    const [isChecking, setIsChecking] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [isLoading, setIsLoading] = useState(!!integrationId);

    // Effect для инициализации
useEffect(() => {
        const initForm = async () => {
            if (integrationId) {
                // ... загрузка существующей ...
            } else {
                // Если создание - проверяем query params
                const params = new URLSearchParams(window.location.search);
                const typeParam = params.get('type'); // Например, "JIRA"
                if (typeParam) {
                    // Преобразуем "JIRA" -> "Jira" для красивого имени
                    const prettyType = typeParam.charAt(0).toUpperCase() + typeParam.slice(1).toLowerCase();
                    setFormData(prev => ({
                        ...prev,
                        type: typeParam, // Селект ожидает значение value (у нас в опциях value="JIRA")
                        name: `${prettyType} Integration`
                    }));
                }
            }
        };
        initForm();
    }, [integrationId, navigate]);

    const handleChange = (field: keyof IntegrationDto, value: any) => {
        setFormData(prev => ({ ...prev, [field]: value }));
    };

    const handleSave = async () => {
        setIsSaving(true);
        try {
            await api.saveIntegration(formData);
            toast.success(integrationId ? 'Интеграция обновлена' : 'Интеграция создана');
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
    // ... конец методов ...

    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''}`;

    if (isLoading) {
        return <div className={styles.loading}><Loader2 className="animate-spin" size={32} /></div>;
    }

    return (
        <div className={containerClass}>
            {/* Header */}
            <div className={styles.header}>
                <div className={styles.breadcrumbs}>
                    <span onClick={() => navigate('/integrations')}>ИНТЕГРАЦИИ</span>
                    {' / '}
                    <strong>{integrationId ? 'РЕДАКТИРОВАНИЕ' : 'НОВАЯ ИНТЕГРАЦИЯ'}</strong>
                </div>
                <h1 className={styles.title}>{formData.name || 'Настройка интеграции'}</h1>
                <p className={styles.description}>
                    {integrationId ? 'Измените параметры подключения к внешнему сервису.' : 'Настройте подключение к внешнему сервису.'}
                </p>
            </div>

            <div className={styles.form}>

                {/* --- 1. ОБЩИЕ ПАРАМЕТРЫ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>Общие параметры</div>

                    <div className={styles.gridRow}>
                        <div className={styles.fieldGroup}>
                            <label className={styles.label}>НАЗВАНИЕ ИНТЕГРАЦИИ</label>
                            <input
                                className={styles.input}
                                value={formData.name}
                                onChange={(e) => handleChange('name', e.target.value)}
                                placeholder="Например: Jira Production"
                            />
                        </div>
                        <div className={styles.fieldGroup}>
                            <label className={styles.label}>ТИП ИНТЕГРАЦИИ</label>
                            <select
                                className={styles.select}
                                value={formData.type}
                                onChange={(e) => handleChange('type', e.target.value)}
                            >
                                <option value="JIRA">Jira</option>       {/* Value в верхнем регистре */}
                                <option value="CONFLUENCE">Confluence</option>
                                <option value="GITHUB">GitHub</option>
                                <option value="JENKINS">Jenkins</option>
                                <option value="ACCESSIBILITY">Accessibility Scanner</option>
                                <option value="NEO4J">Neo4j</option>
                                <option value="CUSTOM">Custom</option>
                            </select>
                        </div>
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>URL БАЗОВОГО СЕРВИСА</label>
                        <input
                            className={styles.input}
                            value={formData.baseUrl}
                            onChange={(e) => handleChange('baseUrl', e.target.value)}
                            placeholder="https://api.example.com"
                        />
                    </div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>ОПИСАНИЕ</label>
                        <textarea
                            className={styles.textarea}
                            value={formData.description}
                            onChange={(e) => handleChange('description', e.target.value)}
                            rows={3}
                            placeholder="Краткое описание назначения интеграции..."
                        />
                    </div>
                </div>

                {/* --- 2. АУТЕНТИФИКАЦИЯ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>Аутентификация</div>

                    <div className={styles.fieldGroup}>
                        <label className={styles.label}>МЕТОД АУТЕНТИФИКАЦИИ</label>
                        <div className={styles.authToggleGroup}>
                            {AUTH_METHODS.map(method => (
                                <button
                                    key={method.id}
                                    className={`${styles.authButton} ${formData.authMethod === method.id ? styles.active : ''}`}
                                    onClick={() => handleChange('authMethod', method.id)}
                                >
                                    {method.label}
                                </button>
                            ))}
                        </div>
                    </div>

                    {formData.authMethod !== 'NONE' && (
                        <>
                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>ИМЯ ПОЛЬЗОВАТЕЛЯ / EMAIL</label>
                                <input
                                    className={styles.input}
                                    value={formData.username}
                                    onChange={(e) => handleChange('username', e.target.value)}
                                    placeholder="user@example.com"
                                />
                            </div>

                            <div className={styles.fieldGroup}>
                                <label className={styles.label}>
                                    {formData.authMethod === 'BASIC' ? 'ПАРОЛЬ' : 'API-КЛЮЧ / ТОКЕН'}
                                </label>
                                <div className={styles.apiKeyRow}>
                                    <input
                                        className={styles.input}
                                        type="password"
                                        value={formData.token}
                                        onChange={(e) => handleChange('token', e.target.value)}
                                        placeholder={formData.token ? "********" : "Введите новый токен"}
                                    />
                                    <button
                                        className={styles.checkButton}
                                        onClick={handleCheckConnection}
                                        disabled={isChecking || !formData.baseUrl}
                                    >
                                        {isChecking ? <Loader2 size={16} className="animate-spin" /> : 'Проверить'}
                                    </button>
                                </div>
                            </div>
                        </>
                    )}
                </div>

                {/* --- 3. СИНХРОНИЗАЦИЯ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>Синхронизация данных</div>

                    <div className={styles.gridRow}>
                         <div className={styles.fieldGroup}>
                            <label className={styles.label}>ЧАСТОТА (CRON)</label>
                            <input
                                className={styles.input}
                                value={formData.syncFrequency}
                                onChange={(e) => handleChange('syncFrequency', e.target.value)}
                                placeholder="0 0 * * * *"
                            />
                        </div>
                        <div className={styles.fieldGroup}>
                            <label className={styles.label}>МАКС. АРТЕФАКТОВ</label>
                            <input
                                type="number"
                                className={styles.input}
                                value={formData.maxArtifacts}
                                onChange={(e) => handleChange('maxArtifacts', Number(e.target.value))}
                            />
                        </div>
                    </div>
                     <div className={styles.fieldGroup}>
                        <label className={styles.label}>ДАТА НАЧАЛА</label>
                        <input
                            type="date"
                            className={styles.input}
                            value={formData.syncStartDate}
                            onChange={(e) => handleChange('syncStartDate', e.target.value)}
                        />
                    </div>
                </div>

                 {/* --- 4. СПЕЦИФИЧЕСКИЕ --- */}
                <div className={styles.sectionGroup}>
                    <div className={styles.sectionTitle}>Специфические параметры</div>
                     <div className={styles.fieldGroup}>
                        <label className={styles.label}>JSON КОНФИГУРАЦИЯ</label>
                        <textarea
                            className={styles.textarea}
                            value={formData.customParams}
                            onChange={(e) => handleChange('customParams', e.target.value)}
                            rows={3}
                            placeholder="{}"
                            style={{fontFamily: 'monospace'}}
                        />
                    </div>
                </div>

                <div className={styles.footer}>
                     {integrationId && (
                        <button className={styles.deleteButton} title="Удалить интеграцию" onClick={handleDelete}>
                            <Trash2 size={20} />
                        </button>
                     )}

                    <div className={styles.rightActions} style={{marginLeft: 'auto'}}>
                        <span className={styles.cancelLink} onClick={() => navigate('/integrations')}>Отмена</span>
                        <button className={styles.submitButton} onClick={handleSave} disabled={isSaving}>
                            {isSaving ? (integrationId ? 'Обновление...' : 'Создание...') : (integrationId ? 'Обновить' : 'Создать')}
                        </button>
                    </div>
                </div>
            </div>
        </div>
    );
};
