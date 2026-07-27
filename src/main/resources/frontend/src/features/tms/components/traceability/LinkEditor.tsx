import React, { useState, useEffect } from 'react';
import { Search, Link2, Trash2, Plus, Loader2 } from 'lucide-react';
import * as requirementsApi from '../../api/requirementsApi';
import { LinkType, RequirementLinkDto } from '../../api/requirementsApi';
import { getTestCasesByProject } from '../../api/testCaseApi';
import { TestCase } from '../../types';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './styles/Traceability.module.css';

interface LinkEditorProps {
    isOpen: boolean;
    onClose: () => void;
    projectId: string;
    requirementId: string;
    requirementTitle: string;
    onLinkCreated?: () => void;
    onLinkDeleted?: () => void;
}

const LINK_TYPES: { value: LinkType; label: string; description: string }[] = [
    { value: 'COVERS', label: 'Покрывает', description: 'Тест-кейс полностью покрывает требование' },
    { value: 'PARTIALLY_COVERS', label: 'Частично покрывает', description: 'Тест-кейс покрывает часть требования' },
    { value: 'RELATED', label: 'Связано', description: 'Тест-кейс связан с требованием' },
];

const isLinkType = (value: string): value is LinkType => {
    return LINK_TYPES.some((type) => type.value === value);
};

export const LinkEditor: React.FC<LinkEditorProps> = ({
    isOpen,
    onClose,
    projectId,
    requirementId,
    requirementTitle,
    onLinkCreated,
    onLinkDeleted,
}) => {
    const [existingLinks, setExistingLinks] = useState<RequirementLinkDto[]>([]);
    const [availableTestCases, setAvailableTestCases] = useState<TestCase[]>([]);
    const [searchQuery, setSearchQuery] = useState('');
    const [selectedTestCase, setSelectedTestCase] = useState<string>('');
    const [selectedLinkType, setSelectedLinkType] = useState<LinkType>('COVERS');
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
            setExistingLinks(linksData);
            setAvailableTestCases(testCasesData);
        } catch (error) {
            console.error('Не удалось загрузить данные редактора связей:', error);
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
                linkType: selectedLinkType,
            });
            await loadData();
            setSelectedTestCase('');
            setSelectedLinkType('COVERS');
            onLinkCreated?.();
        } catch (error) {
            console.error('Не удалось создать связь:', error);
        } finally {
            setCreating(false);
        }
    };

    const handleLinkTypeChange = (value: string) => {
        if (isLinkType(value)) {
            setSelectedLinkType(value);
        }
    };

    const handleDeleteLink = async (linkId: string) => {
        if (!await confirmAction('Удалить связь?')) return;

        setDeletingId(linkId);
        try {
            await requirementsApi.deleteLink(linkId);
            setExistingLinks(prev => prev.filter(l => l.id !== linkId));
            onLinkDeleted?.();
        } catch (error) {
            console.error('Не удалось удалить связь:', error);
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
                                                    {link.testCaseTitle || link.testCase?.title || `TC-${link.testCaseId.slice(0, 8)}`}
                                                </span>
                                                <div className={styles.linkMeta}>
                                                    <span className={styles.linkType}>
                                                        {requirementsApi.getLinkTypeLabel(link.linkType)}
                                                    </span>
                                                    <span className={styles.confidence} style={{ fontSize: 0 }}>
                                                        <span style={{ fontSize: '12px' }}>{formatConfidence(link.confidence)} уверенности</span>
                                                        {link.confidence}% уверенности
                                                    </span>
                                                    {link.linkedBy === 'AI' && (
                                                        <span className={styles.aiBadge}>ИИ</span>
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
                                    onChange={e => handleLinkTypeChange(e.target.value)}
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
