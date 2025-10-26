import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import { EmotionStateHistoryDto } from '../../types';
import { LineChart, Line, XAxis, YAxis, Tooltip, ResponsiveContainer } from 'recharts';
import { Info } from 'lucide-react';
import { Tooltip as UiTooltip } from '../../components/Tooltip';
import styles from './EmotionStateWidget.module.css';

const METRIC_DEFINITIONS = {
    confidence: { label: 'Уверенность', color: 'var(--color-green)', description: 'Уверенность AI в своих ответах и действиях. Растет от успехов и падает от ошибок.' },
    satisfaction: { label: 'Удовлетворение', color: 'var(--color-blue)', description: 'Отражает положительный фидбэк от пользователей. Растет, когда пользователи оценивают ответы как полезные.' },
    curiosity: { label: 'Любопытство', color: 'var(--color-yellow)', description: 'Стремление к исследованию. Растет, когда система сталкивается с пробелами в знаниях.' },
    fatigue: { label: 'Усталость', color: 'var(--color-orange)', description: 'Накопленный "стресс" от ошибок и сбоев. Высокое значение может привести к снижению производительности.' },
    boredom: { label: 'Скука', color: 'var(--color-gray)', description: 'Возникает от выполнения однотипных задач. Мотивирует к поиску новых, более сложных целей.' },
    growth: { label: 'Рост', color: 'var(--color-purple)', description: 'Накопленное стремление к самосовершенствованию. Растет при решении сложных задач и мотивирует к рефакторингу.' },
};

type MetricKey = keyof typeof METRIC_DEFINITIONS;

/**
 * Кастомный компонент для легенды, располагающийся справа от графика.
 */
const CustomLegend = () => (
    <div className={styles.legendContainer}>
        {Object.entries(METRIC_DEFINITIONS).map(([key, config]) => (
            <div key={key} className={styles.legendItem}>
                <div className={styles.legendMarker} style={{ backgroundColor: config.color }} />
                <div className={styles.legendText}>
                    <span className={styles.legendLabel}>{config.label}</span>
                    <p className={styles.legendDescription}>{config.description}</p>
                </div>
            </div>
        ))}
    </div>
);


/**
 * Виджет для отображения "эмоционального" состояния AI в динамике.
 * Показывает график изменения ключевых метрик во времени с информативной легендой.
 */
export const EmotionStateWidget: React.FC = () => {
    const { data: history, isLoading, error } = useQuery<EmotionStateHistoryDto[]>({
        queryKey: ['emotionStateHistory'],
        queryFn: api.getEmotionStateHistory,
        refetchInterval: 10000,
        select: (data) => data.sort((a, b) => new Date(a.timestamp).getTime() - new Date(b.timestamp).getTime())
    });

    if (isLoading) return <div className={styles.widgetContainer}>Загрузка состояния...</div>;
    if (error) return <div className={styles.widgetContainer}>Ошибка: {error.message}</div>;
    if (!history || history.length === 0) return <div className={styles.widgetContainer}>Нет данных для отображения.</div>;

    const formattedData = history.map(item => ({
        ...item,
        time: new Date(item.timestamp).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' }),
    }));

    return (
        <div className={styles.widgetContainer}>
            <h2 className={styles.widgetTitle}>Динамика эмоционального состояния</h2>
            <div className={styles.mainContent}>
                <div className={styles.chartWrapper}>
                    <ResponsiveContainer width="100%" height={350}>
                        <LineChart data={formattedData} margin={{ top: 5, right: 20, left: -15, bottom: 5 }}>
                            <XAxis dataKey="time" stroke="hsl(var(--muted-foreground))" fontSize="12px" />
                            <YAxis domain={[0, 1]} stroke="hsl(var(--muted-foreground))" fontSize="12px" />
                            <Tooltip
                                contentStyle={{
                                    backgroundColor: 'hsl(var(--popover))',
                                    borderColor: 'hsl(var(--border))',
                                    color: 'hsl(var(--popover-foreground))'
                                }}
                                formatter={(value: number, name) => [`${(value * 100).toFixed(0)}%`, METRIC_DEFINITIONS[name as MetricKey].label]}
                            />
                            {Object.entries(METRIC_DEFINITIONS).map(([key, config]) => (
                                 <Line
                                    key={key}
                                    type="monotone"
                                    dataKey={key}
                                    stroke={config.color}
                                    strokeWidth={2}
                                    dot={{ r: 2, fill: config.color }}
                                    activeDot={{ r: 5 }}
                                 />
                            ))}
                        </LineChart>
                    </ResponsiveContainer>
                </div>
                <CustomLegend />
            </div>
        </div>
    );
};
