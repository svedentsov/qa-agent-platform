import {
  PushFeedbackBanner,
  PushFeedbackBody,
} from '../PushQualityPlatformUi';
import {
  Pencil,
  Trash2,
} from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { confirmAction } from '@/components/confirmation/confirmAction';
import type { ContextMenuItem } from '../../../components/menu';
import {
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  DEFAULT_TABLE_PAGE_SIZE,
  DateCell,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  TABLE_PAGE_SIZE_OPTIONS,
  type ColumnDef,
  type SortState,
} from '../../../components/table';
import {
  FilterButton,
  FilterDropdown,
  SearchInput,
} from '../../../components/table-toolbar';
import { useRouter } from '../../../hooks/useRouter';
import {
  abandonPushProfileDraft,
  createPushProfileVersionDraft,
  createPushProfileIdempotencyKey,
  deletePushProfileFamily,
  getPushProfileDraft,
  reopenPushProfileAbandonedDraft,
  retirePushProfileVersion,
  type PushProfileCatalog,
  type PushProfileFamily,
} from '../pushProfileApi';
import {
  pushProfileErrorMessage,
  pushProfileFamilyHref,
} from '../pushProfileModel';
import { pushProfileKeys } from '../pushProfileQueryKeys';
import { PushDataTable } from '../PushDataTable';
import { PushQualityNavigationLink } from '../PushQualityNavigationLink';
import { usePushProfileFamilies } from '../usePushProfileResources';
import styles from '../PushProfileWorkspace.module.css';
import {
  statusLabel,
  tableStatusTone,
  ProfileLoading,
  ProfileError,
} from './PushProfileDraftEditor';

export const PushProfileCatalogView = ({
  projectId,
  catalog,
  canEdit,
}: {
  projectId: string;
  catalog: PushProfileCatalog;
  canEdit: boolean;
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const families = usePushProfileFamilies(projectId);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [catalogSort, setCatalogSort] = useState<SortState>({
    field: 'name',
    desc: false,
  });
  const [deletingFamilyIds, setDeletingFamilyIds] = useState<Set<string>>(new Set());
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [resumingFamilyId, setResumingFamilyId] = useState<string | null>(null);
  const [resumeError, setResumeError] = useState<string | null>(null);

  if (families.isLoading && !families.data) {
    return <ProfileLoading label="Загружаем профили проверок…" />;
  }
  if (families.isError && !families.data) {
    return <ProfileError error={families.error} onRetry={() => { void families.refetch(); }} />;
  }

  const items = families.data ?? [];
  const visibleItems = items.filter((family) => {
    const query = search.trim().toLocaleLowerCase('ru-RU');
    const matchesSearch = !query
      || family.name.toLocaleLowerCase('ru-RU').includes(query);
    const matchesStatus = statusFilter === 'ALL' || family.status === statusFilter;
    return matchesSearch && matchesStatus;
  });
  const familyHref = (family: PushProfileFamily): string | null => {
    if (family.draftId) {
      return pushProfileFamilyHref(
        family.profileFamilyId,
        projectId,
        { draftId: family.draftId },
      );
    }
    if (family.latestVersion) {
      return pushProfileFamilyHref(
        family.profileFamilyId,
        projectId,
        { version: family.latestVersion },
      );
    }
    return null;
  };
  const openFamily = (family: PushProfileFamily) => {
    const href = familyHref(family);
    if (href) navigate(href);
  };
  const canDeleteFamily = (family: PushProfileFamily): boolean => canEdit && (
    (family.status === 'DRAFT' && Boolean(family.draftId))
    || (family.status === 'PUBLISHED' && family.latestVersion !== null)
    || family.status === 'ABANDONED'
    || family.status === 'RETIRED'
  );
  const canContinueFamily = (family: PushProfileFamily): boolean => canEdit && (
    (family.status === 'DRAFT' && Boolean(family.draftId))
    || family.status === 'ABANDONED'
    || ((family.status === 'PUBLISHED' || family.status === 'RETIRED')
      && family.latestVersion !== null)
  );
  const openFamilyInNewTab = (family: PushProfileFamily) => {
    const href = familyHref(family);
    if (href) window.open(href, '_blank', 'noopener,noreferrer');
  };
  const deleteFamilyResources = async (family: PushProfileFamily) => {
    const isDraft = family.status === 'DRAFT';
    const removesFamilyFromCatalog = family.status === 'ABANDONED'
      || family.status === 'RETIRED'
      || (isDraft && family.latestVersion === null);
    if (isDraft && family.draftId) {
      const currentDraft = await getPushProfileDraft(projectId, family.draftId);
      if (currentDraft.resource.status !== 'DRAFT') {
        throw new Error('Черновик уже недоступен для удаления. Обновите список профилей.');
      }
      await abandonPushProfileDraft(
        projectId,
        family.draftId,
        currentDraft.etag,
        createPushProfileIdempotencyKey('delete-draft'),
      );
      if (removesFamilyFromCatalog) {
        await deletePushProfileFamily(
          projectId,
          family.profileFamilyId,
          createPushProfileIdempotencyKey('delete-family'),
        );
      }
    } else if (family.status === 'PUBLISHED' && family.latestVersion !== null) {
      await retirePushProfileVersion(
        projectId,
        family.profileFamilyId,
        family.latestVersion,
        'REMOVED_BY_USER',
        createPushProfileIdempotencyKey('delete-profile'),
      );
    } else if (removesFamilyFromCatalog) {
      await deletePushProfileFamily(
        projectId,
        family.profileFamilyId,
        createPushProfileIdempotencyKey('delete-family'),
      );
    }
  };
  const deleteFamilies = async (familiesToDelete: PushProfileFamily[]) => {
    if (deletingFamilyIds.size > 0 || resumingFamilyId || familiesToDelete.length === 0) return;
    if (familiesToDelete.some(family => !canDeleteFamily(family))) return;

    const isBulk = familiesToDelete.length > 1;
    const familyIds = new Set(familiesToDelete.map(family => family.profileFamilyId));
    const familyNames = familiesToDelete.map(family => `«${family.name}»`).join(', ');
    const family = familiesToDelete[0];
    const isDraft = family.status === 'DRAFT';
    const removesAlreadyClosedFamily = family.status === 'ABANDONED'
      || family.status === 'RETIRED';
    const confirmed = await confirmAction(isBulk ? {
      title: `Удалить выбранные профили (${familiesToDelete.length})?`,
      message: `Будут обработаны выбранные профили: ${familyNames}. Для каждого профиля выполнится действие удаления согласно его статусу, история сохранится.`,
      confirmLabel: `Удалить ${familiesToDelete.length}`,
      cancelLabel: 'Отмена',
      tone: 'danger',
    } : {
      title: removesAlreadyClosedFamily
        ? 'Удалить профиль из списка?'
        : isDraft ? 'Удалить черновик профиля?' : 'Удалить профиль?',
      message: removesAlreadyClosedFamily
        ? `Профиль «${family.name}» будет удалён из рабочего списка. История профиля сохранится.`
        : isDraft
        ? `Черновик «${family.name}» станет недоступен для редактирования. Опубликованные версии профиля не изменятся.`
        : `Опубликованная версия «${family.name}» будет выведена из использования, а история сохранится.`,
      confirmLabel: removesAlreadyClosedFamily
        ? 'Удалить профиль'
        : isDraft ? 'Удалить черновик' : 'Удалить профиль',
      cancelLabel: 'Отмена',
      tone: 'danger',
    });
    if (!confirmed) return;

    setDeletingFamilyIds(familyIds);
    setDeleteError(null);
    let completedCount = 0;
    try {
      for (const familyToDelete of familiesToDelete) {
        await deleteFamilyResources(familyToDelete);
        completedCount += 1;
      }
      setSelectedIds(current => {
        const next = new Set(current);
        familyIds.forEach(id => next.delete(id));
        return next;
      });
    } catch (error) {
      const prefix = isBulk && completedCount > 0
        ? `Удалено ${completedCount} из ${familiesToDelete.length} выбранных профилей. `
        : '';
      setDeleteError(`${prefix}${pushProfileErrorMessage(error)}`);
      setSelectedIds(current => {
        const next = new Set(current);
        familiesToDelete.slice(0, completedCount).forEach(item => next.delete(item.profileFamilyId));
        return next;
      });
    } finally {
      await families.refetch();
      setDeletingFamilyIds(new Set());
    }
  };
  const continueProfileWork = async (family: PushProfileFamily) => {
    if (!canContinueFamily(family) || deletingFamilyIds.size > 0 || resumingFamilyId) return;

    if (family.status === 'DRAFT') {
      openFamilyInNewTab(family);
      return;
    }

    const isAbandoned = family.status === 'ABANDONED';
    const sourceVersion = family.latestVersion;
    const confirmed = await confirmAction({
      title: 'Продолжить работу с профилем?',
      message: isAbandoned
        ? `Будет создан новый рабочий черновик профиля «${family.name}» на основе последней сохранённой формы. Отменённый черновик останется в истории.`
        : `Будет создан новый рабочий черновик профиля «${family.name}» на основе версии v${sourceVersion}. Исходная версия останется без изменений.`,
      confirmLabel: 'Продолжить работу',
      cancelLabel: 'Отмена',
      tone: 'warning',
    });
    if (!confirmed) return;

    if (!isAbandoned && sourceVersion === null) return;

    const editorWindow = window.open('about:blank', '_blank', 'noopener,noreferrer');
    setResumingFamilyId(family.profileFamilyId);
    setResumeError(null);
    try {
      const envelope = isAbandoned
        ? await reopenPushProfileAbandonedDraft(
            projectId,
            family.profileFamilyId,
            createPushProfileIdempotencyKey('reopen-abandoned-draft'),
          )
        : await createPushProfileVersionDraft(
            projectId,
            family.profileFamilyId,
            sourceVersion,
            createPushProfileIdempotencyKey('create-version-draft'),
          );
      queryClient.setQueryData(
        pushProfileKeys.draft(projectId, envelope.resource.id),
        envelope,
      );
      await families.refetch();
      const href = pushProfileFamilyHref(
        envelope.resource.profileFamilyId,
        projectId,
        { draftId: envelope.resource.id },
      );
      if (editorWindow && !editorWindow.closed) {
        editorWindow.location.href = href;
      } else {
        navigate(href);
      }
    } catch (error) {
      editorWindow?.close();
      setResumeError(pushProfileErrorMessage(error));
    } finally {
      setResumingFamilyId(null);
    }
  };
  const getProfileContextMenuItems = (
    family: PushProfileFamily,
    actionItems: PushProfileFamily[],
  ): ContextMenuItem[] => {
    const actionBusy = deletingFamilyIds.size > 0 || resumingFamilyId !== null;
    const hasMultipleSelection = actionItems.length > 1;
    const allSelectedFamiliesCanBeDeleted = actionItems.every(canDeleteFamily);
    return [
      {
        key: 'continue',
        label: 'Продолжить работу',
        icon: <Pencil size={16} aria-hidden="true" />,
        disabled: hasMultipleSelection || !canContinueFamily(family) || actionBusy,
        onClick: () => { void continueProfileWork(family); },
      },
      {
        key: 'delete',
        label: hasMultipleSelection
          ? `Удалить выбранные (${actionItems.length})`
          : 'Удалить',
        icon: <Trash2 size={16} aria-hidden="true" />,
        variant: 'danger',
        disabled: !allSelectedFamiliesCanBeDeleted || actionBusy,
        onClick: () => { void deleteFamilies(actionItems); },
      },
    ];
  };
  const columns: ColumnDef<PushProfileFamily>[] = [
    {
      key: 'checkbox',
      label: '',
      width: CHECKBOX_COLUMN_WIDTH,
      sortable: false,
      visible: true,
      order: 0,
    },
    {
      key: 'name',
      label: 'Профиль',
      width: '220px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 1,
      render: (family) => familyHref(family) ? (
        <PushQualityNavigationLink
            className={styles.profileNameLink}
            href={familyHref(family) ?? '#'}
            title={family.name}
            onClick={(event) => {
              event.stopPropagation();
            }}
            onNavigate={() => openFamily(family)}
          >
            {family.name}
          </PushQualityNavigationLink>
      ) : (
        <span className={styles.profileNameStatic} title={family.name}>
          {family.name}
        </span>
      ),
    },
    {
      key: 'description',
      label: 'Описание',
      width: 'minmax(280px, 1fr)',
      stretch: true,
      sortable: true,
      visible: true,
      order: 2,
      render: (family) => (
        <span className={styles.profileDescription} title={family.description}>
          {family.description || '—'}
        </span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 3,
      render: (family) => (
        <TableStatusBadge
          tone={tableStatusTone(family.status)}
          data-status={family.status}
          title={statusLabel(family.status)}
        >
          {statusLabel(family.status)}
        </TableStatusBadge>
      ),
    },
    {
      key: 'latestVersion',
      label: 'Версия',
      width: '72px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 4,
      align: 'right',
      render: (family) => family.latestVersion ? `v${family.latestVersion}` : '—',
    },
    {
      key: 'defaultProfile',
      label: 'Назначение',
      width: '112px',
      stretch: false,
      sortable: true,
      visible: true,
      order: 5,
      render: (family) => family.defaultProfile
        ? <TableStatusBadge tone="accent">По умолчанию</TableStatusBadge>
        : '—',
    },
    {
      key: 'createdAt',
      label: 'Создано',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 6,
      stretch: false,
      render: (family) => <DateCell date={family.createdAt} includeTime />,
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: DATE_TIME_COLUMN_WIDTH,
      sortable: true,
      visible: true,
      order: 7,
      stretch: false,
      render: (family) => <DateCell date={family.updatedAt} includeTime />,
    },
  ];

  return (
    <div
      className={`${styles.catalog} data-table-list-shell`}
      data-push-profile-v1-catalog="true"
    >
      <h2 className={styles.visuallyHidden}>Профили проверок</h2>

      {resumeError && (
        <PushFeedbackBanner intent="error" title="Не удалось продолжить работу">
          <PushFeedbackBody>
            {resumeError} Повторите попытку.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {deleteError && (
        <PushFeedbackBanner intent="error" title="Не удалось удалить профиль">
          <PushFeedbackBody>
            {deleteError} Повторите попытку.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {families.isError && families.data && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Показаны ранее загруженные профили. Обновление временно недоступно.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <PushDataTable
        ariaLabel="Профили проверок"
        tableId="push-profile-v1-catalog"
        columnOrderRevision={2}
        columnVisibilityRevision={2}
        className={styles.profileTable}
        data={visibleItems}
        defaultColumns={columns}
        configurable
        pagination={{
          initialPageSize: DEFAULT_TABLE_PAGE_SIZE,
          pageSizeOptions: TABLE_PAGE_SIZE_OPTIONS,
        }}
        getItemId={(family) => family.profileFamilyId}
        getRowLabel={(family) => family.name}
        getAdditionalContextMenuItems={canEdit ? getProfileContextMenuItems : undefined}
        selectedIds={selectedIds}
        onSelectIds={setSelectedIds}
        processingIds={deletingFamilyIds.size > 0 || resumingFamilyId
          ? new Set([...deletingFamilyIds, resumingFamilyId].filter(
            (id): id is string => Boolean(id),
          ))
          : undefined}
        sortState={catalogSort}
        onSort={(field) => setCatalogSort((current) => ({
          field,
          desc: current.field === field ? !current.desc : false,
        }))}
        emptyMessage="Профилей пока нет. Создайте профиль, выберите проверки и опубликуйте его."
        toolbar={{
          className: styles.catalogToolbar,
          left: (
            <>
              <SearchInput
                aria-label="Поиск профилей"
                value={search}
                onChange={setSearch}
                placeholder="Найти профиль…"
              />
              <FilterButton
                tooltip={statusFilter === 'ALL' ? 'Фильтры' : 'Фильтры: 1'}
                active={statusFilter !== 'ALL'}
                count={statusFilter === 'ALL' ? 0 : 1}
                onClearFilters={() => setStatusFilter('ALL')}
                dropdown={(
                  <FilterDropdown
                    configs={[{
                      key: 'status',
                      label: 'Статус',
                      options: [
                        { value: 'PUBLISHED', label: 'Опубликован' },
                        { value: 'DRAFT', label: 'Черновик' },
                        { value: 'ABANDONED', label: 'Черновик отменён' },
                        { value: 'RETIRED', label: 'Выведен из использования' },
                      ],
                    }]}
                    values={{ status: statusFilter === 'ALL' ? null : statusFilter }}
                    onChange={(_, value) => setStatusFilter(value ?? 'ALL')}
                    onClear={() => setStatusFilter('ALL')}
                  />
                )}
              />
            </>
          ),
        }}
      />

    </div>
  );
};
