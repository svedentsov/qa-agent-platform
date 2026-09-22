import { useQuery } from '@tanstack/react-query';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { useState } from 'react';
import { Button } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import { listPushProfileAudits } from './pushProfileApi';
import { pushProfileFamilyHref, pushProfileWithProject } from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushSpinner } from './PushQualityPlatformUi';
import styles from './PushProfileWorkspace.module.css';

const PAGE_SIZE = 20;

/** Read-only usage across the family's exact published versions; no audit payloads. */
export const PushProfileAuditsPanel = ({
  projectId,
  familyId,
}: {
  projectId: string;
  familyId: string;
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const audits = useQuery({
    queryKey: pushProfileKeys.audits(projectId, familyId, page, PAGE_SIZE),
    queryFn: ({ signal }) => listPushProfileAudits(projectId, familyId, page, PAGE_SIZE, signal),
    enabled: Boolean(projectId && familyId),
    retry: false,
  });
  const data = audits.data;
  const ready = !audits.isLoading && !audits.isError && data;

  return (
    <section
      id="profile-rail-panel-audits"
      role="tabpanel"
      aria-labelledby="profile-rail-tab-audits"
      className={`${styles.draftSummarySection} ${styles.draftVersionsPanel}`}
      aria-busy={audits.isFetching}
    >
      <div className={styles.draftSummaryHeading}><h2>Аудиты</h2></div>
      <p className={styles.draftVersionDescription}>
        Файлы аудитов, запущенных с любой версией этого профиля.
      </p>
      {audits.isLoading && <PushSpinner label="Загружаем аудиты…" />}
      {audits.isError && (
        <>
          <p className={styles.draftVersionState} role="alert">
            Не удалось загрузить аудиты профиля.
          </p>
          <Button size="small" appearance="subtle" onClick={() => { void audits.refetch(); }}>
            Повторить загрузку
          </Button>
        </>
      )}
      {ready && data.totalItems === 0 && (
        <p className={styles.draftVersionState} role="status">
          Этот профиль ещё не использовался в аудитах.
        </p>
      )}
      {ready && data.items.length > 0 && (
        <ul className={styles.draftVersionList} aria-label="Файлы аудитов профиля">
          {data.items.map(audit => {
            const auditHref = pushProfileWithProject(
              `/ai-agent-testing/push-quality/${encodeURIComponent(audit.runId)}`,
              projectId,
            );
            const versionHref = pushProfileFamilyHref(
              familyId,
              projectId,
              { version: audit.profileVersion },
            );
            return (
              <li className={styles.draftVersionItem} key={audit.runId}>
                <PushQualityNavigationLink
                  className={styles.profileAuditFileLink}
                  href={auditHref}
                  onNavigate={() => navigate(auditHref)}
                >
                  {audit.sourceFilename?.trim() || 'Файл без названия'}
                </PushQualityNavigationLink>
                <PushQualityNavigationLink
                  className={styles.profileAuditVersionLink}
                  href={versionHref}
                  onNavigate={() => navigate(versionHref)}
                >
                  Версия профиля {audit.profileVersion}
                </PushQualityNavigationLink>
              </li>
            );
          })}
        </ul>
      )}
      {ready && data.totalItems > 0 && (
        <div className={styles.profileAuditPagination}>
          <span className={styles.draftVersionState} role="status">
            {data.items.length > 0
              ? `${page * PAGE_SIZE + 1}–${page * PAGE_SIZE + data.items.length} из ${data.totalItems}`
              : 'На этой странице аудитов больше нет.'}
          </span>
          <div className={styles.profileAuditPageActions}>
            <Button
              size="small"
              appearance="subtle"
              icon={<ChevronLeft />}
              aria-label="Предыдущие аудиты"
              disabled={page === 0 || audits.isFetching}
              onClick={() => setPage(current => Math.max(0, current - 1))}
            />
            <Button
              size="small"
              appearance="subtle"
              icon={<ChevronRight />}
              aria-label="Следующие аудиты"
              disabled={page + 1 >= data.totalPages || audits.isFetching}
              onClick={() => setPage(current => current + 1)}
            />
          </div>
        </div>
      )}
    </section>
  );
};
