import React, { useState, useEffect, useMemo, useCallback } from 'react';
import { 
  Search,
  AlertTriangle,
  Pencil,
  Trash2,
  Plus,
  ArrowLeft,
  Copy
} from 'lucide-react';
import {
  RequirementDto,
  RequirementLinkDto,
  TraceabilityMatrixDto,
  CoverageStats,
  getProjectRequirements,
  getTraceabilityMatrix,
  getCoverageStats,
  getRequirementLinks,
  approveRequirement,
  rejectRequirement,
  deleteRequirement,
  deleteLink
} from '../../api/requirementsApi';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import { LinkEditor } from './LinkEditor';
import { RequirementsTable } from './RequirementsTable';
import { RequirementsGrid } from './RequirementsGrid';
import { RequirementEditor } from './RequirementEditor';
import { ViewModeToggle, SearchInput, FilterButton, FilterDropdown, FilterConfig, BulkActionButton } from '../../../../components/table-toolbar';
import { useTableSelection } from '../../../../components/table';
import styles from './styles/Traceability.module.css';

type ViewMode = 'list' | 'grid';

interface TraceabilityPageProps {
  projectId: string;
  onShowGraph?: () => void;
}

export const TraceabilityPage: React.FC<TraceabilityPageProps> = ({
  projectId,
  onShowGraph
}) => {
  const [viewMode, setViewMode] = useState<ViewMode>(() => {
    const saved = localStorage.getItem('requirementsViewMode');
    return (saved === 'grid' || saved === 'list') ? saved : 'list';
  });

  useEffect(() => {
    localStorage.setItem('requirementsViewMode', viewMode);
  }, [viewMode]);

  const [requirements, setRequirements] = useState<RequirementDto[]>([]);
  const [matrix, setMatrix] = useState<TraceabilityMatrixDto | null>(null);
  const [stats, setStats] = useState<CoverageStats | null>(null);
  const [linksMap, setLinksMap] = useState<Record<string, RequirementLinkDto[]>>({});
  const [loading, setLoading] = useState(true);
  const [searchQuery, setSearchQuery] = useState('');
  const [filters, setFilters] = useState<{
    status: string | null;
    type: string | null;
    priority: string | null;
  }>({
    status: null,
    type: null,
    priority: null,
  });
  const [selectedRequirement, setSelectedRequirement] = useState<RequirementDto | null>(null);
  const [showLinkEditor, setShowLinkEditor] = useState(false);
  const [linkEditorRequirement, setLinkEditorRequirement] = useState<RequirementDto | null>(null);
  const [showRequirementEditor, setShowRequirementEditor] = useState(false);
  const [editingRequirement, setEditingRequirement] = useState<RequirementDto | null>(null);
  const [deletingRequirement, setDeletingRequirement] = useState<RequirementDto | null>(null);

  useEffect(() => {
    loadData();
  }, [projectId]);

  const loadData = async () => {
    setLoading(true);
    try {
      const [reqs, matrixData, statsData] = await Promise.all([
        getProjectRequirements(projectId),
        getTraceabilityMatrix(projectId),
        getCoverageStats(projectId)
      ]);

      setRequirements(reqs || []);
      setMatrix(matrixData);
      setStats(statsData);

      // Load links for each requirement
      if (reqs && reqs.length > 0) {
        const linksPromises = reqs.map(req => 
          getRequirementLinks(req.id).then(links => ({ id: req.id, links: links || [] }))
        );
        const linksResults = await Promise.all(linksPromises);
        const newLinksMap: Record<string, RequirementLinkDto[]> = {};
        linksResults.forEach(({ id, links }) => {
          newLinksMap[id] = links;
        });
        setLinksMap(newLinksMap);
      }
    } catch (error) {
      console.error('Failed to load traceability data:', error);
    } finally {
      setLoading(false);
    }
  };

  const handleApprove = async (id: string) => {
    try {
      await approveRequirement(id);
      loadData();
    } catch (error) {
      console.error('Failed to approve:', error);
    }
  };

  const handleReject = async (id: string) => {
    try {
      await rejectRequirement(id);
      loadData();
    } catch (error) {
      console.error('Failed to reject:', error);
    }
  };

  // Filter configs
  const filterConfigs: FilterConfig[] = useMemo(() => [
    {
      key: 'status',
      label: 'Статус',
      options: [
        { value: 'NEW', label: 'Новый' },
        { value: 'APPROVED', label: 'Одобрен' },
        { value: 'REJECTED', label: 'Отклонён' },
        { value: 'uncovered', label: 'Непокрытый' },
        { value: 'partial', label: 'Частично покрытый' },
      ],
    },
    {
      key: 'type',
      label: 'Тип',
      options: [
        { value: 'FUNCTIONAL', label: 'Функциональный' },
        { value: 'NON_FUNCTIONAL', label: 'Нефункциональный' },
        { value: 'BUSINESS', label: 'Бизнес' },
        { value: 'TECHNICAL', label: 'Технический' },
      ],
    },
    {
      key: 'priority',
      label: 'Приоритет',
      options: [
        { value: 'HIGH', label: 'Высокий' },
        { value: 'MEDIUM', label: 'Средний' },
        { value: 'LOW', label: 'Низкий' },
      ],
    },
  ], []);

  const hasActiveFilters = filters.status !== null || filters.type !== null || filters.priority !== null;
  const activeFiltersCount = [filters.status, filters.type, filters.priority].filter(Boolean).length;

  const clearFilters = useCallback(() => {
    setFilters({ status: null, type: null, priority: null });
  }, []);

  const handleFilterChange = useCallback((key: string, value: string | null) => {
    setFilters(prev => ({
      ...prev,
      [key]: value,
    }));
  }, []);

  const filteredRequirements = useMemo(() => {
    let result = [...requirements];

    // Filter by status
    if (filters.status) {
      if (filters.status === 'uncovered') {
        result = result.filter(req => {
          const links = linksMap[req.id] || [];
          return links.length === 0;
        });
      } else if (filters.status === 'partial') {
        result = result.filter(req => {
          const links = linksMap[req.id] || [];
          return links.length > 0 && links.length < 2;
        });
      } else {
        result = result.filter(req => req.status === filters.status);
      }
    }

    // Filter by type
    if (filters.type) {
      result = result.filter(req => req.type === filters.type);
    }

    // Filter by priority
    if (filters.priority) {
      result = result.filter(req => req.priority === filters.priority);
    }

    // Filter by search
    if (searchQuery) {
      const query = searchQuery.toLowerCase();
      result = result.filter(req => 
        req.title.toLowerCase().includes(query) ||
        req.description?.toLowerCase().includes(query)
      );
    }

    return result;
  }, [requirements, filters, searchQuery, linksMap]);

  const getCoverageForRequirement = (reqId: string): number => {
    const row = matrix?.requirements?.find(r => r.id === reqId);
    return row?.coverageScore || 0;
  };

  // Coverage scores map
  const coverageScores = useMemo(() => {
    const scores: Record<string, number> = {};
    requirements.forEach(req => {
      scores[req.id] = getCoverageForRequirement(req.id);
    });
    return scores;
  }, [requirements, matrix]);

  // Selection
  const requirementIds = requirements.map(r => r.id);
  const {
    selectedIds,
    clearSelection,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(requirementIds);

  const handleEditRequirement = useCallback((req: RequirementDto) => {
    setSelectedRequirement(req);
  }, []);

  // Открыть редактор связей
  const handleOpenLinkEditor = useCallback((req: RequirementDto) => {
    setLinkEditorRequirement(req);
    setShowLinkEditor(true);
  }, []);

  // Открыть редактор требования
  const handleOpenRequirementEditor = useCallback((req: RequirementDto) => {
    setEditingRequirement(req);
    setShowRequirementEditor(true);
  }, []);

  // Закрыть редактор требования
  const handleCloseRequirementEditor = useCallback(() => {
    setShowRequirementEditor(false);
    setEditingRequirement(null);
  }, []);

  // Удалить требование
  const handleDeleteRequirement = useCallback(async (req: RequirementDto) => {
    try {
      await deleteRequirement(req.id);
      setSelectedRequirement(null);
      loadData();
    } catch (error) {
      console.error('Failed to delete requirement:', error);
    }
  }, []);

  const handleLinksUpdated = () => {
    loadData();
    setShowLinkEditor(false);
    setLinkEditorRequirement(null);
  };

  // ==================== Render Detail Panel ====================
  
  const renderDetailPanel = () => {
    if (!selectedRequirement) return null;

    const links = linksMap[selectedRequirement.id] || [];
    const coverageScore = coverageScores[selectedRequirement.id] || 0;

    return (
      <div className={styles.detailPanel}>
        <div className={styles.detailPanelHeader}>
          <button
            className={`${styles.button} ${styles.buttonSecondary}`}
            onClick={() => setSelectedRequirement(null)}
          >
            <ArrowLeft size={14} />
            Назад
          </button>
        </div>

        <div className={styles.detailHeader}>
          <h2 className={styles.detailTitle}>{selectedRequirement.title}</h2>
          <div className={styles.detailMeta}>
            <RequirementStatusBadge status={selectedRequirement.status} />
            <span style={{ color: '#6b7280' }}>|</span>
            <span>{selectedRequirement.type}</span>
            <span style={{ color: '#6b7280' }}>|</span>
            <span>{selectedRequirement.priority}</span>
          </div>
        </div>

        {selectedRequirement.description && (
          <div className={styles.detailSection}>
            <h3 className={styles.sectionTitle}>Описание</h3>
            <p style={{ color: '#374151', lineHeight: 1.6 }}>
              {selectedRequirement.description}
            </p>
          </div>
        )}

        <div className={styles.detailSection}>
          <h3 className={styles.sectionTitle}>
            Покрытие: {coverageScore.toFixed(0)}%
          </h3>
          <div className={styles.coverageBar} style={{ height: '12px' }}>
            <div
              className={`${styles.coverageFill} ${coverageScore >= 90 ? styles.full : coverageScore >= 50 ? styles.partial : styles.low}`}
              style={{ width: `${coverageScore}%` }}
            />
          </div>
        </div>

        <div className={styles.detailSection}>
          <h3 className={styles.sectionTitle}>
            Связанные тест-кейсы ({links.length})
          </h3>
          
          {links.map(link => (
            <div key={link.id} className={styles.linkedTestCard}>
              <div className={styles.linkedTestHeader}>
                <span className={styles.linkedTestTitle}>
                  {link.testCase?.title || `TC-${link.testCaseId?.slice(0, 8) || 'unknown'}`}
                </span>
                <span style={{ 
                  fontSize: '11px', 
                  padding: '2px 6px', 
                  background: link.linkedBy === 'AI' ? '#ede9fe' : '#dbeafe',
                  borderRadius: '4px',
                  color: link.linkedBy === 'AI' ? '#7c3aed' : '#2563eb'
                }}>
                  {link.linkedBy === 'AI' ? 'AI' : 'Ручная'}
                </span>
              </div>
              <div className={styles.linkedTestMeta}>
                <span>Тип: {link.linkType}</span>
                <span>Уверенность: {(link.confidence * 100).toFixed(0)}%</span>
              </div>
            </div>
          ))}

          {links.length === 0 && (
            <div style={{ 
              padding: '24px', 
              textAlign: 'center', 
              background: '#fef2f2', 
              borderRadius: '8px',
              color: '#dc2626'
            }}>
              <AlertTriangle size={24} style={{ marginBottom: '8px' }} />
              <div>Нет связанных тест-кейсов</div>
            </div>
          )}

          <div style={{ marginTop: '16px', display: 'flex', gap: '8px', flexWrap: 'wrap' }}>
            <button 
              className={`${styles.button} ${styles.buttonPrimary}`}
              onClick={() => handleOpenLinkEditor(selectedRequirement)}
            >
              <Plus size={14} />
              Добавить связь
            </button>
            <button 
              className={`${styles.button} ${styles.buttonSecondary}`}
              onClick={() => handleOpenRequirementEditor(selectedRequirement)}
            >
              <Pencil size={14} />
              Редактировать
            </button>
            <button 
              className={`${styles.button} ${styles.buttonDanger}`}
              onClick={() => setDeletingRequirement(selectedRequirement)}
            >
              <Trash2 size={14} />
              Удалить
            </button>
          </div>
        </div>

        {/* Delete Requirement Confirmation Modal */}
        {deletingRequirement && (
          <div className={styles.modalOverlay}>
            <div className={styles.modal}>
              <h3>Удалить требование?</h3>
              <p style={{ color: '#6b7280', margin: '16px 0' }}>
                Вы уверены, что хотите удалить требование "{deletingRequirement.title}"?
                Это действие нельзя отменить.
              </p>
              <div style={{ display: 'flex', gap: '8px', justifyContent: 'flex-end' }}>
                <button 
                  className={`${styles.button} ${styles.buttonSecondary}`}
                  onClick={() => setDeletingRequirement(null)}
                >
                  Отмена
                </button>
                <button 
                  className={`${styles.button} ${styles.buttonDanger}`}
                  onClick={() => handleDeleteRequirement(deletingRequirement)}
                >
                  Удалить
                </button>
              </div>
            </div>
          </div>
        )}
      </div>
    );
  };

  // ==================== Main Render ====================

  if (loading) {
    return (
      <div className={styles.loading}>
        <div className={styles.spinner} />
        <span style={{ marginLeft: '12px' }}>Загрузка матрицы трассировки...</span>
      </div>
    );
  }

  // Проверяем, есть ли требования вообще (до фильтрации)
  const hasRequirements = requirements.length > 0;
  const showEmptyState = filteredRequirements.length === 0 && !loading;

  return (
    <div className={styles.traceabilityPage}>
      <div className={styles.mainContent}>
        <div className={styles.contentArea}>
          {/* Toolbar - скрываем при отсутствии требований */}
          {hasRequirements && (
            <div className={styles.toolbar}>
              <div className={styles.toolbarLeft}>
                <BulkActionButton
                  icon={<Copy size={16} />}
                  label="Клонировать"
                  onClick={() => {
                    // TODO: Implement clone logic
                    console.log('Clone selected:', Array.from(selectedIds));
                  }}
                  disabled={selectedIds.size === 0}
                  hasSelection={selectedIds.size > 0}
                />
                <BulkActionButton
                  icon={<Trash2 size={16} />}
                  label="Удалить"
                  onClick={() => {
                    // TODO: Implement delete logic
                    console.log('Delete selected:', Array.from(selectedIds));
                  }}
                  disabled={selectedIds.size === 0}
                  hasSelection={selectedIds.size > 0}
                  variant="danger"
                />
              </div>
              <div className={styles.toolbarRight}>
                <SearchInput
                  placeholder="Поиск требований..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                />
                <FilterButton
                  tooltip="Фильтры"
                  active={hasActiveFilters}
                  count={activeFiltersCount}
                  dropdown={
                    <FilterDropdown
                      configs={filterConfigs}
                      values={filters}
                      onChange={handleFilterChange}
                      onClear={hasActiveFilters ? clearFilters : undefined}
                    />
                  }
                />
                <ViewModeToggle value={viewMode} onChange={setViewMode} />
              </div>
            </div>
          )}

          {/* Content - скрываем при отсутствии требований */}
          {!showEmptyState && (
            viewMode === 'grid' ? (
              <div className={styles.gridWrapper}>
                <RequirementsGrid
                  requirements={filteredRequirements}
                  linksMap={linksMap}
                  coverageScores={coverageScores}
                  selectedIds={selectedIds}
                  onSelectRow={selectRow}
                  onEdit={handleEditRequirement}
                  onApprove={handleApprove}
                  onReject={handleReject}
                />
              </div>
            ) : (
              <div className={styles.tableWrapper}>
                <RequirementsTable
                  requirements={filteredRequirements}
                  linksMap={linksMap}
                  coverageScores={coverageScores}
                  selectedIds={selectedIds}
                  onSelectRow={selectRow}
                  onSelectAll={selectAll}
                  onSelectIds={setSelectedIds}
                  isAllSelected={isAllSelected}
                  isIndeterminate={isIndeterminate}
                  onEdit={handleEditRequirement}
                  onApprove={handleApprove}
                  onReject={handleReject}
                />
              </div>
            )
          )}

          {showEmptyState && (
            <div className={styles.emptyState}>
              <div className={styles.emptyIcon}>📋</div>
              <div className={styles.emptyTitle}>Требования не найдены</div>
              <div className={styles.emptyDescription}>
                Измените фильтры или импортируйте требования из документов
              </div>
            </div>
          )}
        </div>

        {/* Detail Panel */}
        {selectedRequirement && renderDetailPanel()}
      </div>

      {/* Link Editor Modal */}
      {showLinkEditor && linkEditorRequirement && (
        <LinkEditor
          isOpen={showLinkEditor}
          onClose={() => {
            setShowLinkEditor(false);
            setLinkEditorRequirement(null);
          }}
          projectId={projectId}
          requirementId={linkEditorRequirement.id}
          requirementTitle={linkEditorRequirement.title}
          onLinkCreated={handleLinksUpdated}
          onLinkDeleted={handleLinksUpdated}
        />
      )}

      {/* Requirement Editor Modal */}
      <RequirementEditor
        isOpen={showRequirementEditor}
        onClose={handleCloseRequirementEditor}
        projectId={projectId}
        onRequirementCreated={() => {
          loadData();
          handleCloseRequirementEditor();
        }}
        requirement={editingRequirement}
      />
    </div>
  );
};