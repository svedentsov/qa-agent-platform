import React, { FC } from 'react';
import { PieChart, Pie, Cell, BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, Legend } from 'recharts';
import type { PipelineStats } from '../types/pipelineApiTypes';
import styles from './PipelineStatsChart.module.css';

interface PipelineStatsChartProps {
    stats: PipelineStats | null;
    pipelineName: string;
}

const COLORS = {
    completed: '#10b981',
    failed: '#ef4444',
    running: '#f59e0b',
    pending: '#64748b'
};

export const PipelineStatsChart: FC<PipelineStatsChartProps> = ({ stats, pipelineName }) => {
    if (!stats) {
        return (
            <div className={styles.noStats}>
                <p>Нет данных о запусках</p>
            </div>
        );
    }

    const pieData = [
        { name: 'Успешно', value: stats.completed, color: COLORS.completed },
        { name: 'С ошибкой', value: stats.failed, color: COLORS.failed }
    ].filter(d => d.value > 0);

    const successRate = stats.total > 0 
        ? Math.round((stats.completed / stats.total) * 100) 
        : 0;

    const avgDurationSec = stats.avgDuration 
        ? Math.round(stats.avgDuration / 1000) 
        : null;

    return (
        <div className={styles.container}>
            <h4 className={styles.title}>Статистика: {pipelineName}</h4>
            
            <div className={styles.statsGrid}>
                {/* Summary Stats */}
                <div className={styles.summaryCard}>
                    <div className={styles.statItem}>
                        <span className={styles.statValue}>{stats.total}</span>
                        <span className={styles.statLabel}>Всего запусков</span>
                    </div>
                    <div className={styles.statItem}>
                        <span className={styles.statValue} style={{ color: COLORS.completed }}>
                            {stats.completed}
                        </span>
                        <span className={styles.statLabel}>Успешных</span>
                    </div>
                    <div className={styles.statItem}>
                        <span className={styles.statValue} style={{ color: COLORS.failed }}>
                            {stats.failed}
                        </span>
                        <span className={styles.statLabel}>С ошибкой</span>
                    </div>
                    {avgDurationSec && (
                        <div className={styles.statItem}>
                            <span className={styles.statValue}>{avgDurationSec}с</span>
                            <span className={styles.statLabel}>Среднее время</span>
                        </div>
                    )}
                </div>

                {/* Success Rate Pie Chart */}
                {pieData.length > 0 && (
                    <div className={styles.chartCard}>
                        <div className={styles.chartTitle}>Успешность</div>
                        <ResponsiveContainer width="100%" height={150}>
                            <PieChart>
                                <Pie
                                    data={pieData}
                                    cx="50%"
                                    cy="50%"
                                    innerRadius={40}
                                    outerRadius={60}
                                    paddingAngle={2}
                                    dataKey="value"
                                >
                                    {pieData.map((entry, index) => (
                                        <Cell key={`cell-${index}`} fill={entry.color} />
                                    ))}
                                </Pie>
                                <Tooltip 
                                    formatter={(value: number) => [`${value} запусков`, '']}
                                />
                            </PieChart>
                        </ResponsiveContainer>
                        <div className={styles.successRate}>
                            <span className={styles.rateValue} style={{ 
                                color: successRate >= 80 ? COLORS.completed : 
                                       successRate >= 50 ? COLORS.running : COLORS.failed 
                            }}>
                                {successRate}%
                            </span>
                            <span className={styles.rateLabel}>успешность</span>
                        </div>
                    </div>
                )}
            </div>
        </div>
    );
};
