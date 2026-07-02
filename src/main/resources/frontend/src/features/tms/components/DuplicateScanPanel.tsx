import React, { useState, useCallback } from 'react';
import { X, Search, Settings, ChevronDown, ChevronUp, Filter } from 'lucide-react';
import { DuplicateScanProgress } from './DuplicateScanProgress';
import { DuplicatePairCard } from './DuplicatePairCard';
import { DuplicateActionModal } from './DuplicateActionModal';
import {
  DuplicatePair,
  DuplicateScanResult,
  DuplicateActionTypeType,
  SimilarityCategoryType,
  SimilarityCategoryLabels,
  ScanStage,
  ScanStageType
} from '../types';
import { scanForDuplicates, applyDuplicateAction } from '../api/duplicateScanApi';
import styles from './DuplicateScanPanel.module.css';

interface DuplicateScanPanelProps {
  projectId: string;
  testCaseIds: string[];
  onClose: () => void;
  onActionApplied?: () => void;
  onViewTestCase?: (id: string) => void;
  onScanningStateChange?: (isScanning: boolean) => void;
}

type ViewState = 'config' | 'scanning' | 'results';

export const DuplicateScanPanel: React.FC<DuplicateScanPanelProps> = ({
  projectId,
  testCaseIds,
  onClose,
  onActionApplied,
  onViewTestCase,
  onScanningStateChange
}) => {
  const [viewState, setViewState] = useState<ViewState>('config');
  const [similarityThreshold, setSimilarityThreshold] = useState(0.7);
  const [includeActions, setIncludeActions] = useState(true);
  const [isScanning, setIsScanning] = useState(false);
  const [scanResult, setScanResult] = useState<DuplicateScanResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  
  // Progress state
  const [progress, setProgress] = useState(0);
  const [stage, setStage] = useState<ScanStageType>(ScanStage.LOADING_TEST_CASES);
  const [message, setMessage] = useState('');
  const [foundDuplicates, setFoundDuplicates] = useState<DuplicatePair[]>([]);
  
  // Filter state
  const [categoryFilter, setCategoryFilter] = useState<SimilarityCategoryType | 'ALL'>('ALL');
  const [showFilters, setShowFilters] = useState(false);
  
  // Modal state
  const [selectedPair, setSelectedPair] = useState<DuplicatePair | null>(null);
  const [isModalOpen, setIsModalOpen] = useState(false);
  const [processedPairs, setProcessedPairs] = useState<Set<string>>(new Set());

  const handleStartScan = useCallback(async () => {
    setIsScanning(true);
    onScanningStateChange?.(true);
    setError(null);
    setViewState('scanning');
    setProgress(0);
    setStage(ScanStage.LOADING_TEST_CASES);
    setMessage('Запуск сканирования...');
    setFoundDuplicates([]);

    try {
      // Simulate progress updates since backend doesn't have SSE yet
      const progressInterval = setInterval(() => {
        setProgress(prev => {
          if (prev >= 90) {
            clearInterval(progressInterval);
            return prev;
          }
          return prev + 10;
        });
      }, 500);

      // Stage simulation
      setTimeout(() => {
        setStage(ScanStage.CALCULATING_SIMILARITY);
        setMessage('Расчёт матрицы схожести...');
      }, 1000);

      setTimeout(() => {
        setStage(ScanStage.ANALYZING_PAIRS);
        setMessage('Анализ пар с помощью ИИ...');
      }, 2000);

      const result = await scanForDuplicates({
        testCaseIds,
        projectId,
        similarityThreshold,
        includeActions
      });

      clearInterval(progressInterval);
      setProgress(100);
      setStage(ScanStage.COMPLETED);
      setMessage('Сканирование завершено');
      setScanResult(result);
      setFoundDuplicates(result.pairs);
      
      setTimeout(() => {
        setViewState('results');
      }, 500);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Ошибка сканирования');
      setViewState('config');
    } finally {
      setIsScanning(false);
      onScanningStateChange?.(false);
    }
  }, [testCaseIds, projectId, similarityThreshold, includeActions, onScanningStateChange]);

  const handleApplyAction = useCallback(async (action: DuplicateActionTypeType, reason?: string) => {
    if (!selectedPair || !scanResult) return;

    try {
      await applyDuplicateAction({
        sessionId: scanResult.scanId,
        primaryTestCaseId: selectedPair.testCaseAId,
        duplicateTestCaseId: selectedPair.testCaseBId,
        action,
        reason
      });

      // Mark pair as processed
      const pairKey = `${selectedPair.testCaseAId}-${selectedPair.testCaseBId}`;
      setProcessedPairs(prev => new Set([...prev, pairKey]));
      
      onActionApplied?.();
    } catch (err) {
      throw err;
    }
  }, [selectedPair, scanResult, onActionApplied]);

  const handleOpenModal = useCallback((pair: DuplicatePair, action: DuplicateActionTypeType) => {
    setSelectedPair(pair);
    setIsModalOpen(true);
  }, []);

  const filteredPairs = React.useMemo(() => {
    if (categoryFilter === 'ALL') {
      return foundDuplicates;
    }
    return foundDuplicates.filter(pair => pair.category === categoryFilter);
  }, [foundDuplicates, categoryFilter]);

  const categoryCounts = React.useMemo(() => {
    const counts: Record<string, number> = {};
    foundDuplicates.forEach(pair => {
      counts[pair.category] = (counts[pair.category] || 0) + 1;
    });
    return counts;
  }, [foundDuplicates]);

  const isPairProcessed = (pair: DuplicatePair): boolean => {
    const pairKey = `${pair.testCaseAId}-${pair.testCaseBId}`;
    return processedPairs.has(pairKey);
  };

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.panel} onClick={(e) => e.stopPropagation()}>
      <div className={styles.header}>
        <h2 className={styles.title}>Поиск дубликатов</h2>
        <button className={styles.closeButton} onClick={onClose}>
          <X size={20} />
        </button>
      </div>

      <div className={styles.content}>
        {viewState === 'config' && (
          <div className={styles.configSection}>
            <div className={styles.infoBox}>
              <Search size={20} className={styles.infoIcon} />
              <div>
                <p className={styles.infoText}>
                  Выбрано тест-кейсов: <strong>{testCaseIds.length}</strong>
                </p>
                <p className={styles.infoSubtext}>
                  Система найдёт похожие тест-кейсы и предложит действия
                </p>
              </div>
            </div>

            {error && (
              <div className={styles.error}>
                {error}
              </div>
            )}

            <div className={styles.settingsGroup}>
              <label className={styles.settingLabel}>Режим поиска</label>
              <div className={styles.presets}>
                <button
                  className={`${styles.presetButton} ${similarityThreshold === 0.9 ? styles.presetActive : ''}`}
                  onClick={() => setSimilarityThreshold(0.9)}
                >
                  <span className={styles.presetTitle}>🎯 Точные дубликаты</span>
                  <span className={styles.presetDesc}>90% — почти идентичные тесты</span>
                </button>
                <button
                  className={`${styles.presetButton} ${similarityThreshold === 0.7 ? styles.presetActive : ''}`}
                  onClick={() => setSimilarityThreshold(0.7)}
                >
                  <span className={styles.presetTitle}>🔍 Похожие тесты</span>
                  <span className={styles.presetDesc}>70% — схожий смысл, разное описание</span>
                </button>
                <button
                  className={`${styles.presetButton} ${similarityThreshold === 0.5 ? styles.presetActive : ''}`}
                  onClick={() => setSimilarityThreshold(0.5)}
                >
                  <span className={styles.presetTitle}>📊 Все связанные</span>
                  <span className={styles.presetDesc}>50% — тесты одной области</span>
                </button>
              </div>
            </div>

            <div className={styles.settingsGroup}>
              <label className={styles.checkboxLabel}>
                <input
                  type="checkbox"
                  checked={includeActions}
                  onChange={e => setIncludeActions(e.target.checked)}
                />
                <span>Включить рекомендации по действиям (ИИ)</span>
              </label>
            </div>

            <button
              className={styles.scanButton}
              onClick={handleStartScan}
              disabled={testCaseIds.length < 2}
            >
              <Search size={18} />
              Запустить сканирование
            </button>

            {testCaseIds.length < 2 && (
              <p className={styles.warning}>
                Выберите минимум 2 тест-кейса для сканирования
              </p>
            )}
          </div>
        )}

        {viewState === 'scanning' && (
          <div className={styles.scanningSection}>
            <DuplicateScanProgress
              stage={stage}
              progress={progress}
              message={message}
              foundDuplicates={foundDuplicates}
            />
          </div>
        )}

        {viewState === 'results' && (
          <div className={styles.resultsSection}>
            {scanResult && (
              <div className={styles.summary}>
                <div className={styles.summaryStats}>
                  <div className={styles.statItem}>
                    <span className={styles.statValue}>{scanResult.totalScanned}</span>
                    <span className={styles.statLabel}>Просканировано</span>
                  </div>
                  <div className={styles.statItem}>
                    <span className={styles.statValue}>{scanResult.duplicateCount}</span>
                    <span className={styles.statLabel}>Дубликатов</span>
                  </div>
                  <div className={styles.statItem}>
                    <span className={styles.statValue}>{Math.round(scanResult.durationMs / 1000)}с</span>
                    <span className={styles.statLabel}>Время</span>
                  </div>
                </div>
              </div>
            )}

            <div className={styles.filterSection}>
              <button
                className={styles.filterToggle}
                onClick={() => setShowFilters(!showFilters)}
              >
                <Filter size={16} />
                Фильтры
                {showFilters ? <ChevronUp size={16} /> : <ChevronDown size={16} />}
              </button>

              {showFilters && (
                <div className={styles.filterOptions}>
                  <button
                    className={`${styles.filterOption} ${categoryFilter === 'ALL' ? styles.active : ''}`}
                    onClick={() => setCategoryFilter('ALL')}
                  >
                    Все ({foundDuplicates.length})
                  </button>
                  {Object.entries(categoryCounts).map(([category, count]) => (
                    <button
                      key={category}
                      className={`${styles.filterOption} ${categoryFilter === category ? styles.active : ''}`}
                      onClick={() => setCategoryFilter(category as SimilarityCategoryType)}
                    >
                      {SimilarityCategoryLabels[category as SimilarityCategoryType]} ({count})
                    </button>
                  ))}
                </div>
              )}
            </div>

            <div className={styles.pairsList}>
              {filteredPairs.length === 0 ? (
                <div className={styles.emptyState}>
                  <Search size={48} className={styles.emptyIcon} />
                  <p>Дубликаты не найдены</p>
                </div>
              ) : (
                filteredPairs.map((pair, index) => (
                  <div 
                    key={`${pair.testCaseAId}-${pair.testCaseBId}`}
                    className={`${styles.pairWrapper} ${isPairProcessed(pair) ? styles.processed : ''}`}
                  >
                    {isPairProcessed(pair) && (
                      <div className={styles.processedBadge}>Обработано</div>
                    )}
                    <DuplicatePairCard
                      pair={pair}
                      onApplyAction={handleOpenModal}
                      onViewTestCase={onViewTestCase}
                    />
                  </div>
                ))
              )}
            </div>
          </div>
        )}
      </div>

        {selectedPair && (
          <DuplicateActionModal
            pair={selectedPair}
            isOpen={isModalOpen}
            onClose={() => {
              setIsModalOpen(false);
              setSelectedPair(null);
            }}
            onConfirm={handleApplyAction}
          />
        )}
      </div>
    </div>
  );
};
