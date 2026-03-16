import React from 'react';
import { X, ExternalLink, AlertCircle, CheckCircle } from 'lucide-react';
import { SimilarityAnalysisResponse } from '../api/similarityApi';
import styles from './SimilarTestCasesModal.module.css';

interface SimilarTestCasesModalProps {
    isOpen: boolean;
    onClose: () => void;
    testCaseId: string;
    projectId: string;
    results: SimilarityAnalysisResponse | null;
    isLoading: boolean;
    onNavigateToTestCase: (id: string) => void;
}

const categoryLabels: Record<string, string> = {
    EXACT_DUPLICATE: 'Точный дубликат',
    SEMANTIC_DUPLICATE: 'Семантический дубликат',
    HIGHLY_SIMILAR: 'Высокая схожесть',
    SIMILAR: 'Похожий',
    RELATED: 'Связанный',
};

const categoryColors: Record<string, string> = {
    EXACT_DUPLICATE: '#ef4444',
    SEMANTIC_DUPLICATE: '#f97316',
    HIGHLY_SIMILAR: '#eab308',
    SIMILAR: '#22c55e',
    RELATED: '#3b82f6',
};

export const SimilarTestCasesModal: React.FC<SimilarTestCasesModalProps> = ({
    isOpen,
    onClose,
    testCaseId,
    projectId,
    results,
    isLoading,
    onNavigateToTestCase,
}) => {
    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={onClose}>
            <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                <div className={styles.header}>
                    <h2>Похожие тест-кейсы</h2>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <div className={styles.content}>
                    {isLoading ? (
                        <div className={styles.loading}>
                            <div className={styles.spinner}></div>
                            <p>Поиск похожих тест-кейсов...</p>
                        </div>
                    ) : results ? (
                        <>
                            <div className={styles.summary}>
                                <span>Найдено: {results.totalFound} похожих тест-кейсов</span>
                                <span>Время анализа: {results.analysisTimeMs} мс</span>
                            </div>

                            {results.similarCases.length === 0 ? (
                                <div className={styles.empty}>
                                    <CheckCircle size={48} />
                                    <p>Похожих тест-кейсов не найдено</p>
                                </div>
                            ) : (
                                <div className={styles.list}>
                                    {results.similarCases.map((similar) => (
                                        <div
                                            key={similar.id}
                                            className={styles.card}
                                            onClick={() => onNavigateToTestCase(similar.id)}
                                        >
                                            <div className={styles.cardHeader}>
                                                <h3>{similar.title}</h3>
                                                <span
                                                    className={styles.category}
                                                    style={{ backgroundColor: categoryColors[similar.category] }}
                                                >
                                                    {categoryLabels[similar.category]}
                                                </span>
                                            </div>

                                            <div className={styles.scoreBar}>
                                                <div
                                                    className={styles.scoreFill}
                                                    style={{ width: `${similar.similarityScore * 100}%` }}
                                                />
                                                <span className={styles.scoreText}>
                                                    {(similar.similarityScore * 100).toFixed(0)}% схожесть
                                                </span>
                                            </div>

                                            {similar.matchReasons.length > 0 && (
                                                <div className={styles.reasons}>
                                                    <strong>Причины совпадения:</strong>
                                                    <ul>
                                                        {similar.matchReasons.map((reason, idx) => (
                                                            <li key={idx}>{reason}</li>
                                                        ))}
                                                    </ul>
                                                </div>
                                            )}

                                            {similar.differences.length > 0 && (
                                                <div className={styles.differences}>
                                                    <strong>Отличия:</strong>
                                                    <ul>
                                                        {similar.differences.map((diff, idx) => (
                                                            <li key={idx}>{diff}</li>
                                                        ))}
                                                    </ul>
                                                </div>
                                            )}

                                            <button className={styles.navigateButton}>
                                                <ExternalLink size={16} />
                                                Открыть
                                            </button>
                                        </div>
                                    ))}
                                </div>
                            )}
                        </>
                    ) : (
                        <div className={styles.empty}>
                            <AlertCircle size={48} />
                            <p>Нет результатов анализа</p>
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};