import React, { useEffect, useState } from 'react';
import { useIssuesStore } from '../store/useIssuesStore';
import { IssueListItem } from './IssueListItem';
import { IssueTableView } from './IssueTableView';
import { IssueFilterPanel } from './IssueFilterPanel';
import { IssuesPageToolbar } from './IssuesPageToolbar';
import { Pagination } from './Pagination';
import { Loader2, Plus } from 'lucide-react';
import styles from './IssuesListContent.module.css';

interface IssuesListContentProps {
  projectId?: string | null;
  onCreateIssue: () => void;
  onEditIssue: (issueId: string) => void;
}

export const IssuesListContent: React.FC<IssuesListContentProps> = ({
  projectId,
  onCreateIssue,
  onEditIssue
}) => {
  const issues = useIssuesStore(state => state.issues);
  const loading = useIssuesStore(state => state.loading);
  const searchFilters = useIssuesStore(state => state.searchFilters);
  const totalElements = useIssuesStore(state => state.totalElements);
  const searchIssues = useIssuesStore(state => state.searchIssues);
  const fetchIssuesByProject = useIssuesStore(state => state.fetchIssuesByProject);

  const [viewMode, setViewMode] = useState<'table' | 'list'>('list');
  const [showFilters, setShowFilters] = useState(false);

  useEffect(() => {
    if (projectId) {
      fetchIssuesByProject(projectId);
    }
  }, [projectId, fetchIssuesByProject]);

  const handleSearch = (query: string) => {
    if (!projectId) {
      return;
    }

    searchIssues({
      ...searchFilters,
      projectId,
      query
    });
  };

  if (loading && issues.length === 0) {
    return (
      <div className={styles.loadingContainer}>
        <Loader2 className={styles.spinner} size={32} />
        <span>Loading issues...</span>
      </div>
    );
  }

  return (
    <div className={styles.container}>
      <IssuesPageToolbar
        totalCount={totalElements}
        viewMode={viewMode}
        onViewModeChange={setViewMode}
        onSearch={handleSearch}
        onCreateIssue={onCreateIssue}
        onToggleFilters={() => setShowFilters(!showFilters)}
      />

      {showFilters && (
        <IssueFilterPanel
          filters={searchFilters}
          onFiltersChange={(newFilters) => {
            if (!projectId) {
              return;
            }

            searchIssues({
              ...searchFilters,
              ...newFilters,
              projectId,
              page: 0
            });
          }}
          onClear={() => {
            if (!projectId) {
              return;
            }

            searchIssues({
              projectId,
              page: 0,
              size: searchFilters.size
            });
          }}
        />
      )}

      <div className={styles.content}>
        {!projectId ? (
          <div className={styles.emptyState}>
            <h3>Project is not selected</h3>
            <p>Open `/issues/projects/{projectId}` or pass `projectId` in query params before loading or creating issues.</p>
          </div>
        ) : issues.length === 0 ? (
          <div className={styles.emptyState}>
            <h3>No issues in this project</h3>
            <p>Create the first issue to start working.</p>
            <button
              className={styles.createButton}
              onClick={onCreateIssue}
            >
              <Plus size={16} />
              Create issue
            </button>
          </div>
        ) : (
          viewMode === 'list' ? (
            <div className={styles.issuesList}>
              {issues.map(issue => (
                <IssueListItem
                  key={issue.id}
                  issue={issue}
                  onClick={() => onEditIssue(issue.id)}
                />
              ))}
            </div>
          ) : (
            <IssueTableView
              issues={issues}
              onIssueClick={onEditIssue}
            />
          )
        )}

        {projectId && totalElements > 0 && (
          <Pagination
            currentPage={searchFilters.page}
            totalPages={Math.ceil(totalElements / searchFilters.size)}
            totalElements={totalElements}
            pageSize={searchFilters.size}
            onPageChange={(page) => searchIssues({
              ...searchFilters,
              projectId,
              page
            })}
          />
        )}
      </div>
    </div>
  );
};
