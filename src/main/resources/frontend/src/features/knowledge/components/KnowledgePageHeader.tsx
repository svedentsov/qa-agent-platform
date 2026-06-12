import React from 'react';
import { Bot, FileText, Home, Settings, Upload } from 'lucide-react';
import { Button } from '../../../components';
import { KnowledgeSpacesNav } from './KnowledgeSpacesNav';
import styles from './KnowledgePageHeader.module.css';

interface KnowledgePageHeaderProps {
  currentSpaceId: string | null;
  onSelectSpace: (spaceId: string | null) => void;
  onOpenSpace?: (spaceId: string | null) => void;
  onArtifactAgentsClick?: () => void;
  onConfigClick?: () => void;
  onCreatePage: () => void;
  onUploadFiles: () => void;
  className?: string;
}

export const KnowledgePageHeader: React.FC<KnowledgePageHeaderProps> = ({
  currentSpaceId,
  onSelectSpace,
  onOpenSpace,
  onArtifactAgentsClick,
  onConfigClick,
  onCreatePage,
  onUploadFiles,
  className = '',
}) => {
  const handleShowAllItems = () => {
    if (onOpenSpace) {
      onOpenSpace(null);
      return;
    }

    onSelectSpace(null);
  };

  return (
    <div className={`${styles.knowledgePageHeader} ${className}`}>
      <div className={styles.spacesSlot}>
        <Button
          className={`${styles.headerIconButton} ${styles.homeButton}`}
          variant={currentSpaceId ? 'secondary' : 'black'}
          onClick={handleShowAllItems}
          title="Показать все страницы и файлы"
          aria-label="Показать все страницы и файлы"
          icon={<Home size={18} />}
          iconOnly
        />
        <KnowledgeSpacesNav
          currentSpaceId={currentSpaceId}
          onSelectSpace={onSelectSpace}
          onOpenSpace={onOpenSpace}
        />
      </div>
      <div className={styles.pageHeaderActions}>
        {onArtifactAgentsClick && (
          <Button
            className={styles.headerIconButton}
            variant="secondary"
            onClick={onArtifactAgentsClick}
            title="Артефактные агенты"
            aria-label="Артефактные агенты"
            icon={<Bot size={18} />}
            iconOnly
          />
        )}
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
