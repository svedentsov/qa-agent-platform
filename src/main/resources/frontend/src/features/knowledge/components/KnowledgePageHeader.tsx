import React from 'react';
import { BarChart3, FileText, Settings, Upload } from 'lucide-react';
import { Button } from '../../../components';
import { KnowledgeSpacesNav } from './KnowledgeSpacesNav';
import styles from './KnowledgePageHeader.module.css';

interface KnowledgePageHeaderProps {
  currentSpaceId: string | null;
  onSelectSpace: (spaceId: string | null) => void;
  onOpenSpace?: (spaceId: string | null) => void;
  onAnalyticsClick: () => void;
  onConfigClick?: () => void;
  onCreatePage: () => void;
  onUploadFiles: () => void;
  analyticsActive?: boolean;
  analyticsLabel?: string;
  analyticsTitle?: string;
  className?: string;
}

export const KnowledgePageHeader: React.FC<KnowledgePageHeaderProps> = ({
  currentSpaceId,
  onSelectSpace,
  onOpenSpace,
  onAnalyticsClick,
  onConfigClick,
  onCreatePage,
  onUploadFiles,
  analyticsActive = false,
  analyticsLabel = analyticsActive ? 'Список' : 'Аналитика',
  analyticsTitle = analyticsActive ? 'Показать список' : 'Показать дашборд покрытия',
  className = '',
}) => {
  return (
    <div className={`${styles.knowledgePageHeader} ${className}`}>
      <div className={styles.spacesSlot}>
        <KnowledgeSpacesNav
          currentSpaceId={currentSpaceId}
          onSelectSpace={onSelectSpace}
          onOpenSpace={onOpenSpace}
        />
      </div>
      <div className={styles.pageHeaderActions}>
        {onConfigClick && (
          <Button
            className={styles.headerIconButton}
            variant="secondary"
            onClick={onConfigClick}
            title="Конфигурация"
            aria-label="Конфигурация"
            icon={<Settings size={18} />}
            iconOnly
          />
        )}
        <Button
          variant={analyticsActive ? 'black' : 'secondary'}
          onClick={onAnalyticsClick}
          title={analyticsTitle}
          icon={<BarChart3 size={18} />}
        >
          {analyticsLabel}
        </Button>
        <Button
          variant="secondary"
          icon={<FileText size={16} />}
          onClick={onCreatePage}
        >
          Создать страницу
        </Button>
        <Button
          variant="primary"
          icon={<Upload size={16} />}
          onClick={onUploadFiles}
        >
          Загрузить файлы
        </Button>
      </div>
    </div>
  );
};
