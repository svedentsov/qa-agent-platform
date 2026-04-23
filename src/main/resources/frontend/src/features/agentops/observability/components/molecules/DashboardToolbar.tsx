import React from 'react';
import { Download, LayoutGrid, RefreshCw, Save, Trash2 } from 'lucide-react';
import { ObservabilityExportFormat, ObservabilityPresetDto } from '../../types';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface DashboardToolbarProps {
  periodLabel: string;
  freshnessLabel: string;
  exportFormat: ObservabilityExportFormat;
  presets: ObservabilityPresetDto[];
  activePresetId?: string | null;
  onRefresh: () => void;
  onExport: () => void;
  onSavePreset: () => void;
  onDeletePreset: () => void;
  onExportFormatChange: (format: ObservabilityExportFormat) => void;
  onPresetChange: (presetId: string) => void;
  onOpenLayoutEditor: () => void;
  isRefreshing: boolean;
}

export const DashboardToolbar: React.FC<DashboardToolbarProps> = ({
  periodLabel,
  freshnessLabel,
  exportFormat,
  presets,
  activePresetId,
  onRefresh,
  onExport,
  onSavePreset,
  onDeletePreset,
  onExportFormatChange,
  onPresetChange,
  onOpenLayoutEditor,
  isRefreshing,
}) => {
  return (
    <div className={styles.toolbar}>
      <div className={styles.filters}>
        <div className={styles.freshnessChip}>
          <span className={styles.freshnessDot} />
          {freshnessLabel}
        </div>
      </div>
      <div className={styles.actions}>
        <select
          className={styles.inlineSelect}
          value={activePresetId ?? ''}
          onChange={(event) => onPresetChange(event.target.value)}
          aria-label="Dashboard preset"
        >
          <option value="">Пресет по умолчанию</option>
          {presets.map((preset) => (
            <option key={preset.id} value={preset.id}>
              {preset.name}
            </option>
          ))}
        </select>
        <button className={styles.secondaryButton} onClick={onSavePreset} type="button">
          <Save size={14} />
          Сохранить дашборд
        </button>
        <button className={styles.secondaryButton} onClick={onDeletePreset} type="button" disabled={!activePresetId}>
          <Trash2 size={14} />
          Удалить
        </button>
        <button className={styles.secondaryButton} onClick={onOpenLayoutEditor} type="button">
          <LayoutGrid size={14} />
          Раскладка
        </button>
        <select
          className={styles.inlineSelect}
          value={exportFormat}
          onChange={(event) => onExportFormatChange(event.target.value as ObservabilityExportFormat)}
          aria-label="Export format"
        >
          <option value="csv">CSV</option>
          <option value="json">JSON</option>
          <option value="xlsx">XLSX</option>
          <option value="pdf">PDF</option>
        </select>
        <button className={styles.secondaryButton} onClick={onExport} type="button">
          <Download size={14} />
          Экспорт
        </button>
        <button className={styles.primaryButton} onClick={onRefresh} type="button" disabled={isRefreshing}>
          <RefreshCw size={14} className={isRefreshing ? styles.spin : ''} />
          Обновить
        </button>
      </div>
    </div>
  );
};
