import React from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Activity, CheckCircle, AlertCircle, Loader2 } from 'lucide-react';
import { api } from '@/api';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { BufferedInput } from '../composites/BufferedInput';

export const DatabasePanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    const healthCheckMutation = useMutation({
        mutationFn: api.checkDatabaseHealth,
        onSuccess: () => {
            toast.success('Соединение с базой данных установлено!', {
                icon: <CheckCircle color="hsl(142.1 76.2% 36.3%)" />,
                duration: 4000
            });
        },
        onError: (e: Error) => {
            toast.error(`Ошибка соединения: ${e.message}`, {
                icon: <AlertCircle color="hsl(0 84.2% 60.2%)" />,
                duration: 5000
            });
        }
    });

    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <SettingRow label="Connection URL" description="R2DBC строка подключения (перезагрузка требуется)." settingKey="spring.r2dbc.url">
                <BufferedInput
                    value={settings['spring.r2dbc.url'] || ''}
                    onCommit={(val) => updateSetting('spring.r2dbc.url', val)}
                    placeholder="r2dbc:postgresql://localhost:5432/ragdb"
                />
            </SettingRow>

            <SettingRow label="Username" settingKey="spring.r2dbc.username">
                <BufferedInput
                    value={settings['spring.r2dbc.username'] || 'user'}
                    onCommit={(val) => updateSetting('spring.r2dbc.username', val)}
                />
            </SettingRow>

            {/* Добавлено поле Пароль */}
            <SettingRow label="Password" description="Оставьте пустым, чтобы не менять." settingKey="spring.r2dbc.password">
                <BufferedInput
                    type="password"
                    value={settings['spring.r2dbc.password'] || ''}
                    onCommit={(val) => updateSetting('spring.r2dbc.password', val)}
                    placeholder="••••••••"
                />
            </SettingRow>

            {/* Кнопка проверки соединения */}
            <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '0.5rem' }}>
                <button
                    onClick={() => healthCheckMutation.mutate()}
                    disabled={healthCheckMutation.isPending}
                    style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.5rem',
                        padding: '0.5rem 1rem',
                        backgroundColor: 'hsl(var(--secondary))',
                        border: '1px solid hsl(var(--border))',
                        borderRadius: 'var(--radius)',
                        color: 'hsl(var(--foreground))',
                        fontSize: '0.9rem',
                        fontWeight: 500,
                        cursor: healthCheckMutation.isPending ? 'not-allowed' : 'pointer',
                        transition: 'background-color 0.2s'
                    }}
                    onMouseEnter={(e) => e.currentTarget.style.backgroundColor = 'hsl(var(--accent))'}
                    onMouseLeave={(e) => e.currentTarget.style.backgroundColor = 'hsl(var(--secondary))'}
                >
                    {healthCheckMutation.isPending ? (
                        <Loader2 size={16} className="animate-spin" />
                    ) : (
                        <Activity size={16} />
                    )}
                    {healthCheckMutation.isPending ? 'Проверка...' : 'Проверить соединение'}
                </button>
            </div>

            {/* Секция Векторного Индекса */}
            <div style={{ marginTop: '1.5rem', marginBottom: '0.5rem', fontWeight: 600, color: 'hsl(var(--foreground))' }}>HNSW Index Params</div>

            <SettingRow label="M (Connections)" description="Max connections per element." settingKey="app.vector-store.index.m">
                <BufferedInput
                    type="number"
                    value={settings['app.vector-store.index.m'] || '32'}
                    onCommit={(val) => updateSetting('app.vector-store.index.m', val)}
                />
            </SettingRow>
            <SettingRow label="EF Construction" settingKey="app.vector-store.index.ef-construction">
                <BufferedInput
                    type="number"
                    value={settings['app.vector-store.index.ef-construction'] || '128'}
                    onCommit={(val) => updateSetting('app.vector-store.index.ef-construction', val)}
                />
            </SettingRow>
        </div>
    );
};
