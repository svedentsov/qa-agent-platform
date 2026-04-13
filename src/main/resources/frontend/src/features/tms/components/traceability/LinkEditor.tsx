import React, { useState, useEffect } from 'react';
import { Search, Link2, Trash2, Plus, Loader2 } from 'lucide-react';
import * as requirementsApi from '../../api/requirementsApi';
import { getTestCasesByProject } from '../../api/testCaseApi';
import styles from './styles/Traceability.module.css';

interface TestCase {
    id: string;
    title: string;
    status: string;
    type: string;
}

interface RequirementLink {
    id: string;
    requirementId: string;
    testCaseId: string;
    testCaseTitle: string;
    linkType: 'VALIDATES' | 'COVERS' | 'TESTS' | 'VERIFIES';
    confidence: number;
    source: 'MANUAL' | 'AI_SUGGESTED';
}

interface LinkEditorProps {
    isOpen: boolean;
    onClose: () => void;
    projectId: string;
    requirementId: string;
    requirementTitle: string;
    onLinkCreated?: () => void;
    onLinkDeleted?: () => void;
}

const LINK_TYPES = [
    { value: 'VALIDATES', label: 'Валидирует', description: 'Тест проверяет корректность требования' },
    { value: 'COVERS', label: 'Покрывает', description: 'Тест покрывает функциональность требования' },
    { value: 'TESTS', label: 'Тестирует', description: 'Тест проверяет работу требования' },
    { value: 'VERIFIES', label: 'Проверяет', description: 'Тест верифицирует реализацию требования' },
];

export const LinkEditor: React.FC<LinkEditorProps> = ({
    isOpen,
    onClose,
    projectId,
    requirementId,
    requirementTitle,
    onLinkCreated,
    onLinkDeleted,
}) => {
    const [existingLinks, setExistingLinks] = useState<RequirementLink[]>([]);
    const [availableTestCases, setAvailableTestCases] = useState<TestCase[]>([]);
    const [searchQuery, setSearchQuery] = useState('');
    const [selectedTestCase, setSelectedTestCase] = useState<string>('');
    const [selectedLinkType, setSelectedLinkType] = useState<string>('COVERS');
    const [loading, setLoading] = useState(false);
    const [creating, setCreating] = useState(false);
    const [deletingId, setDeletingId] = useState<string | null>(null);

    useEffect(() => {
        if (isOpen && requirementId) {
            loadData();
        }
    }, [isOpen, requirementId]);

    const loadData = async () => {
        setLoading(true);
        try {
            const [linksData, testCasesData] = await Promise.all([
                requirementsApi.getRequirementLinks(requirementId),
                getTestCasesByProject(projectId),
            ]);
            setExistingLinks(linksData as unknown as RequirementLink[]);
            setAvailableTestCases(testCasesData as unknown as TestCase[]);
        } catch (error) {
            console.error('Failed to load link editor data:', error);
        } finally {
            setLoading(false);
        }
    };

    const handleCreateLink = async () => {
        if (!selectedTestCase) return;

        setCreating(true);
        try {
            await requirementsApi.createLink({
                requirementId,
                testCaseId: selectedTestCase,
                linkType: selectedLinkType as any,
            });
            await loadData();
            setSelectedTestCase('');
            setSelectedLinkType('COVERS');
            onLinkCreated?.();
        } catch (error) {
            console.error('Failed to create link:', error);
        } finally {
            setCreating(false);
        }
    };

    const handleDeleteLink = async (linkId: string) => {
        if (!confirm('Удалить связь?')) return;

        setDeletingId(linkId);
        try {
            await requirementsApi.deleteLink(linkId);
            setExistingLinks(prev => prev.filter(l => l.id !== linkId));
            onLinkDeleted?.();
        } catch (error) {
            console.error('Failed to delete link:', error);
        } finally {
            setDeletingId(null);
        }
    };

    const filteredTestCases = availableTestCases.filter(tc =>
        tc.title.toLowerCase().includes(searchQuery.toLowerCase()) &&
        !existingLinks.some(link => link.testCaseId === tc.id)
    );

    const formatConfidence = (value: number): string => {
        const percent = value <= 1 ? value * 100 : value;
        return `${Math.round(percent)}%`;
    };

    if (!isOpen) return null;

    return (
        <div className={styles.modalOverlay} onClick={onClose}>
            <div className={styles.linkEditorModal} onClick={e => e.stopPropagation()}>
                <div className={styles.modalHeader}>
                    <h3>Связи требования</h3>
                    <button className={styles.closeButton} onClick={onClose}>×</button>
                </div>

                <div className={styles.modalBody}>
                    <div className={styles.requirementInfo}>
                        <span className={styles.requirementLabel}>Требование:</span>
                        <span className={styles.requirementTitle}>{requirementTitle}</span>
                    </div>

                    {/* Existing Links */}
                    <div className={styles.section}>
                        <h4>Существующие связи ({existingLinks.length})</h4>
                        {loading ? (
                            <div className={styles.loadingState}>
                                <Loader2 className={styles.spinIcon} size={20} />
                                Загрузка...
                            </div>
                        ) : existingLinks.length === 0 ? (
                            <div className={styles.emptyState}>
                                Нет связанных тест-кейсов
                            </div>
                        ) : (
                            <div className={styles.linksList}>
                                {existingLinks.map(link => (
                                    <div key={link.id} className={styles.linkItem}>
                                        <div className={styles.linkInfo}>
                                            <Link2 size={16} className={styles.linkIcon} />
                                            <div className={styles.linkDetails}>
                                                <span className={styles.testCaseTitle}>
                                                    {link.testCaseTitle}
                                                </span>
                                                <div className={styles.linkMeta}>
                                                    <span className={styles.linkType}>
                                                        {LINK_TYPES.find(t => t.value === link.linkType)?.label}
                                                    </span>
                                                    <span className={styles.confidence} style={{ fontSize: 0 }}>
                                                        <span style={{ fontSize: '12px' }}>{formatConfidence(link.confidence)} уверенности</span>
                                                        {link.confidence}% уверенности
                                                    </span>
                                                    {link.source === 'AI_SUGGESTED' && (
                                                        <span className={styles.aiBadge}>AI</span>
                                                    )}
                                                </div>
                                            </div>
                                        </div>
                                        <button
                                            className={styles.deleteButton}
                                            onClick={() => handleDeleteLink(link.id)}
                                            disabled={deletingId === link.id}
                                        >
                                            {deletingId === link.id ? (
                                                <Loader2 size={16} className={styles.spinIcon} />
                                            ) : (
                                                <Trash2 size={16} />
                                            )}
                                        </button>
                                    </div>
                                ))}
                            </div>
                        )}
                    </div>

                    {/* Add New Link */}
                    <div className={styles.section}>
                        <h4>Добавить связь</h4>
                        
                        <div className={styles.searchField}>
                            <Search size={16} className={styles.searchIcon} />
                            <input
                                type="text"
                                placeholder="Поиск тест-кейса..."
                                value={searchQuery}
                                onChange={e => setSearchQuery(e.target.value)}
                            />
                        </div>

                        <div className={styles.formRow}>
                            <div className={styles.selectField}>
                                <label>Тест-кейс</label>
                                <select
                                    value={selectedTestCase}
                                    onChange={e => setSelectedTestCase(e.target.value)}
                                >
                                    <option value="">Выберите тест-кейс</option>
                                    {filteredTestCases.map(tc => (
                                        <option key={tc.id} value={tc.id}>
                                            {tc.title}
                                        </option>
                                    ))}
                                </select>
                            </div>

                            <div className={styles.selectField}>
                                <label>Тип связи</label>
                                <select
                                    value={selectedLinkType}
                                    onChange={e => setSelectedLinkType(e.target.value)}
                                >
                                    {LINK_TYPES.map(type => (
                                        <option key={type.value} value={type.value}>
                                            {type.label}
                                        </option>
                                    ))}
                                </select>
                            </div>
                        </div>

                        <button
                            className={styles.createButton}
                            onClick={handleCreateLink}
                            disabled={!selectedTestCase || creating}
                        >
                            {creating ? (
                                <>
                                    <Loader2 size={16} className={styles.spinIcon} />
                                    Создание...
                                </>
                            ) : (
                                <>
                                    <Plus size={16} />
                                    Создать связь
                                </>
                            )}
                        </button>
                    </div>
                </div>
            </div>
        </div>
    );
};
