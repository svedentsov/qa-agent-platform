import {
  PushFeedbackBanner,
  PushFeedbackBody,
} from './PushQualityPlatformUi';
import {
  Download,
  RefreshCw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  type ColumnDef,
  type SortState,
  TablePagination,
  TABLE_PAGE_SIZE_OPTIONS,
} from '../../components/table';
import {
  FilterButton,
  FilterDropdown,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { Tooltip } from '../../components/Tooltip';
import { DropdownMenu } from '../../components/menu/molecules';
import { naturalSortCompare } from '../../utils/formatters';
import { downloadPushSourceCsv } from './api';
import { PushDataTable } from './PushDataTable';
import { savePushDownload } from './pushQualityDownloads';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import {
  PUSH_QUALITY_EXTRA_SOURCE_COLUMN_WIDTH,
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS,
} from './pushQualityInputColumnPresentation';
import type { PushColumnMappingProposal } from './types';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = 10;

type CompletenessFilter = 'COMPLETE' | 'WITH_EMPTY' | null;

type PreviewRow = {
  __rowId: string;
  __rowNumber: number;
  values: Record<string, string>;
};

type PreviewSemanticColumn = {
  key: string;
  mappingKey: keyof PushColumnMappingProposal;
  label: string;
  width: string;
};

const SEMANTIC_COLUMNS: PreviewSemanticColumn[] = [{
  key: '__pushTitle',
  mappingKey: 'pushTitle',
  label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
  width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle,
}, {
  key: '__pushText',
  mappingKey: 'pushText',
  label: PUSH_QUALITY_COLUMN_LABELS.pushText,
  width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText,
}, {
  key: '__insightTitle',
  mappingKey: 'insightTitle',
  label: PUSH_QUALITY_COLUMN_LABELS.insightTitle,
  width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightTitle,
}, {
  key: '__insightDescription',
  mappingKey: 'insightDescription',
  label: PUSH_QUALITY_COLUMN_LABELS.insightDescription,
  width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightDescription,
}, {
  key: '__recipient',
  mappingKey: 'id',
  label: 'Пользователь',
  width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.recipient,
}];

type Props = {
  runId?: string;
  provisional?: boolean;
  sectionId?: string;
  headers: string[];
  mapping: PushColumnMappingProposal;
  rows: Array<Record<string, string>>;
  isFetching: boolean;
  isError: boolean;
  onRefresh: () => void;
};

const displayValue = (value: string | undefined): string => (
  value?.trim() || '—'
);

const sourceColumnWidth = (header: string): string => {
  const normalized = header.trim().toLocaleLowerCase('ru-RU')
    .replace(/[\s-]+/g, '_');
  if (/(^|_)(id|user|recipient|customer)(_|$)/.test(normalized)) {
    return PUSH_QUALITY_INPUT_COLUMN_WIDTHS.recipient;
  }
  if (/insight.*title|segment.*name/.test(normalized)) {
    return PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightTitle;
  }
  if (/insight.*description|segment.*detail/.test(normalized)) {
    return PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightDescription;
  }
  if (/text|description|body|message|detail/.test(normalized)) {
    return PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText;
  }
  return PUSH_QUALITY_EXTRA_SOURCE_COLUMN_WIDTH;
};

const compareRows = (
  left: PreviewRow,
  right: PreviewRow,
  sortState: SortState,
  sortHeaders: Map<string, string | null>,
): number => {
  const direction = sortState.desc ? -1 : 1;
  if (sortState.field === '__rowNumber') {
    return (left.__rowNumber - right.__rowNumber) * direction;
  }
  const sourceHeader = sortHeaders.get(sortState.field);
  if (!sourceHeader) return 0;
  return naturalSortCompare(
    left.values[sourceHeader] ?? '',
    right.values[sourceHeader] ?? '',
  ) * direction;
};

export const PushDraftRowsPreviewTable: React.FC<Props> = ({
  runId,
  provisional = false,
  sectionId,
  headers,
  mapping,
  rows,
  isFetching,
  isError,
  onRefresh,
}) => {
  const [searchQuery, setSearchQuery] = useState('');
  const [completenessFilter, setCompletenessFilter] =
    useState<CompletenessFilter>(null);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE);
  const [sortState, setSortState] = useState<SortState>({
    field: '__rowNumber',
    desc: false,
  });
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);

  const tableRows = useMemo<PreviewRow[]>(() => rows.map((values, index) => ({
    __rowId: runId ? `${runId}-${index}` : `preview-${index}`,
    __rowNumber: index + 1,
    values,
  })), [rows, runId]);

  const { columns, sortHeaders } = useMemo<{
    columns: ColumnDef<PreviewRow>[];
    sortHeaders: Map<string, string | null>;
  }>(() => {
    const consumedHeaders = new Set<string>();
    const nextSortHeaders = new Map<string, string | null>();
    const semanticColumns = SEMANTIC_COLUMNS.map((definition, index) => {
      const mappedHeader = mapping[definition.mappingKey];
      const sourceHeader = mappedHeader && headers.includes(mappedHeader)
        ? mappedHeader
        : null;
      if (sourceHeader) consumedHeaders.add(sourceHeader);
      nextSortHeaders.set(definition.key, sourceHeader);
      return {
        key: definition.key,
        label: definition.label,
        width: definition.width,
        sortable: !provisional,
        visible: true,
        order: index + 1,
        sortValue: (row: PreviewRow) => (
          sourceHeader ? row.values[sourceHeader] ?? '' : ''
        ),
        render: (row: PreviewRow) => {
          const value = sourceHeader ? row.values[sourceHeader] : undefined;
          return (
            <span
              className={styles.tableCellLine}
              title={sourceHeader ? value ?? '' : 'Поле не сопоставлено'}
            >
              {displayValue(value)}
            </span>
          );
        },
      } satisfies ColumnDef<PreviewRow>;
    });
    const sourceColumns = headers
      .filter(header => !consumedHeaders.has(header))
      .map((header, index) => {
        const key = `__source:${header}`;
        nextSortHeaders.set(key, header);
        return {
          key,
          label: header,
          width: sourceColumnWidth(header),
          sortable: !provisional,
          visible: true,
          order: SEMANTIC_COLUMNS.length + index + 1,
          sortValue: (row: PreviewRow) => row.values[header] ?? '',
          render: (row: PreviewRow) => (
            <span
              className={styles.tableCellLine}
              title={row.values[header] ?? ''}
            >
              {displayValue(row.values[header])}
            </span>
          ),
        } satisfies ColumnDef<PreviewRow>;
      });
    nextSortHeaders.set('__rowNumber', null);

    return {
      sortHeaders: nextSortHeaders,
      columns: [
      {
        key: '__rowNumber',
        label: 'Строка',
        settingsLabel: 'Номер строки',
        width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.rowNumber,
        stretch: false,
        sortable: !provisional,
        hideSortIcon: true,
        hideable: false,
        visible: true,
        order: 0,
        sortValue: row => row.__rowNumber,
        render: row => (
          <span className={styles.tableCellLine}>{row.__rowNumber}</span>
        ),
      },
        ...semanticColumns,
        ...sourceColumns,
      ],
    };
  }, [
    headers,
    mapping.id,
    mapping.insightDescription,
    mapping.insightTitle,
    mapping.pushText,
    mapping.pushTitle,
    provisional,
  ]);

  const filteredRows = useMemo(() => {
    const query = searchQuery.trim().toLocaleLowerCase('ru-RU');
    return tableRows.filter((row) => {
      const matchesSearch = !query || Object.values(row.values).some(value => (
        value.toLocaleLowerCase('ru-RU').includes(query)
      ));
      if (!matchesSearch) return false;

      const hasEmptyValue = headers.some(header => (
        !(row.values[header] ?? '').trim()
      ));
      if (completenessFilter === 'COMPLETE') return !hasEmptyValue;
      if (completenessFilter === 'WITH_EMPTY') return hasEmptyValue;
      return true;
    });
  }, [completenessFilter, headers, searchQuery, tableRows]);

  const sortedRows = useMemo(() => (
    [...filteredRows].sort((left, right) => (
      compareRows(left, right, sortState, sortHeaders)
    ))
  ), [filteredRows, sortHeaders, sortState]);
  const totalPages = Math.max(Math.ceil(sortedRows.length / pageSize), 1);
  const pageRows = useMemo(() => (
    sortedRows.slice(page * pageSize, (page + 1) * pageSize)
  ), [page, pageSize, sortedRows]);

  useEffect(() => {
    setPage(current => Math.min(current, totalPages - 1));
  }, [totalPages]);

  const sortRows = useCallback((field: string) => {
    setPage(0);
    setSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);

  const downloadSource = useCallback(async () => {
    if (!runId) return;
    setDownloadBusy(true);
    setDownloadError(null);
    try {
      const download = await downloadPushSourceCsv(runId);
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(
        error instanceof Error
          ? error.message
          : 'Не удалось скачать исходный файл.',
      );
    } finally {
      setDownloadBusy(false);
    }
  }, [runId]);

  const hasActiveFilter = completenessFilter != null;
  const tableToolbar = provisional ? undefined : {
    layout: 'table' as const,
    left: (
      <>
        <SearchInput
          className={styles.sourceRowsSearch}
          aria-label="Поиск по строкам"
          placeholder="Поиск по строкам..."
          value={searchQuery}
          onChange={(value) => {
            setPage(0);
            setSearchQuery(value);
          }}
        />
        <FilterButton
          tooltip={hasActiveFilter ? 'Фильтры строк: 1' : 'Фильтры строк'}
          active={hasActiveFilter}
          count={hasActiveFilter ? 1 : 0}
          onClearFilters={() => {
            setPage(0);
            setCompletenessFilter(null);
          }}
          dropdown={(
            <FilterDropdown
              configs={[{
                key: 'completeness',
                label: 'Заполненность',
                options: [
                  { value: 'COMPLETE', label: 'Без пустых значений' },
                  { value: 'WITH_EMPTY', label: 'Есть пустые значения' },
                ],
              }]}
              values={{ completeness: completenessFilter }}
              onChange={(_, value) => {
                setPage(0);
                setCompletenessFilter(value as CompletenessFilter);
              }}
              onClear={() => {
                setPage(0);
                setCompletenessFilter(null);
              }}
            />
          )}
        />
      </>
    ),
    right: (
      <>
        <Tooltip
          content="Экспорт строк файла"
          position="top"
          showOnFocus={false}
          dismissOnClick
        >
          <DropdownMenu
            className={styles.sourceRowsExportMenu}
            triggerIcon={<Download aria-hidden="true" />}
            triggerSize="sm"
            triggerAriaLabel="Экспорт строк файла"
            disabled={downloadBusy}
            minWidth={208}
            items={[{
              key: 'source',
              label: 'Скачать исходный CSV',
              icon: <Download aria-hidden="true" />,
              disabled: downloadBusy,
              onClick: () => void downloadSource(),
            }]}
          />
        </Tooltip>
        <TableToolbarButton
          type="button"
          icon={<RefreshCw />}
          tooltip="Обновить"
          aria-label="Обновить строки файла"
          aria-busy={isFetching}
          disabled={isFetching}
          onClick={onRefresh}
        />
      </>
    ),
  };

  return (
    <section
      id={sectionId}
      className={`${styles.card} ${styles.uploadPreviewCard} table-section-shell`}
      data-table-section="true"
      aria-labelledby="preview-title"
      aria-busy={!provisional && isFetching || undefined}
    >
      <div
        className={`${styles.sectionHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <h2 id="preview-title" data-table-section-title="true">
          Предпросмотр строк файла
        </h2>
        {!provisional && <TablePagination
          className="table-section-heading-pagination"
          currentPage={page + 1}
          totalPages={totalPages}
          pageSize={pageSize}
          pageSizeOptions={[...TABLE_PAGE_SIZE_OPTIONS]}
          showSummaryLabel={false}
          variant="numbered"
          placement="header"
          selectedRowCount={0}
          currentPageRowCount={pageRows.length}
          totalRowCount={sortedRows.length}
          onPageChange={nextPage => setPage(nextPage - 1)}
          onPageSizeChange={(nextPageSize) => {
            setPageSize(nextPageSize);
            setPage(0);
          }}
        />}
      </div>

      {!provisional && isError && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Не удалось обновить предпросмотр. Показаны ранее загруженные строки.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {!provisional && downloadError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{downloadError}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <PushDataTable<PreviewRow>
        key={columns.map(column => `${column.key}:${column.label}`).join('|')}
        tableId="push-quality-upload-preview-v2"
        ariaLabel={provisional
          ? 'Пустой предпросмотр строк файла'
          : 'Строки загруженного файла'}
        data={pageRows}
        defaultColumns={columns}
        configurable={!provisional}
        columnSettingsIconOnly
        className={styles.sourceRowsDataTable}
        getItemId={row => row.__rowId}
        onSort={sortRows}
        sortState={sortState}
        pagination={false}
        stablePaginationHeight
        stablePageSize={pageSize}
        toolbar={tableToolbar}
        emptyMessage={provisional
          ? 'Выберите CSV или XLSX, чтобы увидеть строки файла.'
          : searchQuery.trim() || hasActiveFilter
          ? 'Строки по заданным условиям не найдены'
          : isFetching
            ? 'Восстанавливаем предпросмотр файла…'
            : 'В файле нет строк для предпросмотра'}
      />
    </section>
  );
};
