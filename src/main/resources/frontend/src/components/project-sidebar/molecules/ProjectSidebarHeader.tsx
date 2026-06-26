import type { FC, ReactNode } from 'react';
import { SearchInput } from '../../SearchInput';
import { Heading } from '../../elements';
import { ProjectSidebarCreateButton } from '../atoms';
import styles from '../styles/ProjectSidebar.module.css';

interface ProjectSidebarHeaderProps {
  title: ReactNode;
  titleId: string;
  layout?: 'stacked' | 'searchAction';
  searchValue: string;
  onSearchChange: (value: string) => void;
  searchPlaceholder?: string;
  searchAriaLabel?: string;
  createActionLabel?: string;
  isCreating?: boolean;
  onCreate?: () => void;
}

export const ProjectSidebarHeader: FC<ProjectSidebarHeaderProps> = ({
  title,
  titleId,
  layout = 'stacked',
  searchValue,
  onSearchChange,
  searchPlaceholder = 'Search...',
  searchAriaLabel = 'Search',
  createActionLabel = 'Create',
  isCreating = false,
  onCreate,
}) => {
  if (layout === 'searchAction') {
    return (
      <div className={`${styles.top} ${styles.searchActionTop}`}>
        <Heading id={titleId} level={3} className={styles.visuallyHidden}>
          {title}
        </Heading>

        <div className={styles.searchActionRow}>
          <SearchInput
            value={searchValue}
            onChange={onSearchChange}
            placeholder={searchPlaceholder}
            aria-label={searchAriaLabel}
            wrapperClassName={styles.searchInputInRow}
            isAlwaysHighlighted={!!searchValue}
          />
          {onCreate && (
            <ProjectSidebarCreateButton
              label={createActionLabel}
              isLoading={isCreating}
              onClick={onCreate}
            />
          )}
        </div>
      </div>
    );
  }

  return (
    <div className={styles.top}>
      <div className={styles.sectionHeader}>
        <Heading id={titleId} level={3} className={styles.sectionTitle}>
          {title}
        </Heading>
        {onCreate && (
          <ProjectSidebarCreateButton
            label={createActionLabel}
            isLoading={isCreating}
            onClick={onCreate}
          />
        )}
      </div>

      <SearchInput
        value={searchValue}
        onChange={onSearchChange}
        placeholder={searchPlaceholder}
        aria-label={searchAriaLabel}
        isAlwaysHighlighted={!!searchValue}
      />
    </div>
  );
};
