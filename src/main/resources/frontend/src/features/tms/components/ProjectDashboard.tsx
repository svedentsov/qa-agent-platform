import React, { useCallback, useMemo, useState } from 'react';
import {
  TestCase,
  TestCaseStatus,
  TestCaseStatusLabels,
  TestCaseType,
  TestTypeLabels,
  Priority,
  PriorityLabels,
} from '../types';
import { DataTableToolbar, SearchInput, FilterButton, FilterDropdown, FilterConfig } from '../../../components/table-toolbar';
import styles from './ProjectDashboard.module.css';
import {
  FileText,
  CheckCircle,
  Clock,
  AlertCircle,
  PlayCircle,
} from 'lucide-react';

const DASHBOARD_FILTER_CONFIGS: FilterConfig[] = [
  {
    key: 'status',
    label: 'Статус',
    options: Object.values(TestCaseStatus).map((status) => ({
      value: status,
      label: TestCaseStatusLabels[status],
    })),
  },
  {
    key: 'type',
    label: 'Тип',
    options: Object.values(TestCaseType).map((type) => ({
      value: type,
      label: TestTypeLabels[type],
    })),
  },
  {
    key: 'priority',
    label: 'Приоритет',
    options: Object.values(Priority).map((priority) => ({
      value: priority,
      label: PriorityLabels[priority],
    })),
  },
];

interface ProjectDashboardProps {
  testCases: TestCase[];
}

interface StatCardProps {
  title: string;
  value: number;
  icon: React.ReactNode;
  color: string;
  subtitle?: string;
}

const StatCard: React.FC<StatCardProps> = ({ title, value, icon, color, subtitle }) => (
  <div className={styles.statCard} style={{ borderLeftColor: color }}>
    <div className={styles.statIcon} style={{ color }}>
      {icon}
    </div>
    <div className={styles.statContent}>
      <span className={styles.statValue}>{value}</span>
      <span className={styles.statTitle}>{title}</span>
      {subtitle && <span className={styles.statSubtitle}>{subtitle}</span>}
    </div>
  </div>
);

interface DistributionBarProps {
  label: string;
  value: number;
  total: number;
  color: string;
}

const DistributionBar: React.FC<DistributionBarProps> = ({ label, value, total, color }) => {
  const percentage = total > 0 ? Math.round((value / total) * 100) : 0;

  return (
    <div className={styles.distributionItem}>
      <div className={styles.distributionLabel}>
        <span>{label}</span>
        <span className={styles.distributionCount}>{value}</span>
      </div>
      <div className={styles.distributionBar}>
        <div
          className={styles.distributionFill}
          style={{ width: `${percentage}%`, backgroundColor: color }}
        />
      </div>
      <span className={styles.distributionPercent}>{percentage}%</span>
    </div>
  );
};

export const ProjectDashboard: React.FC<ProjectDashboardProps> = ({ testCases }) => {
  const [searchQuery, setSearchQuery] = useState('');
  const [filters, setFilters] = useState<Record<string, string | null>>({
    status: null,
    type: null,
    priority: null,
  });

  const hasActiveFilters = Object.values(filters).some(value => value !== null);
  const activeFiltersCount = Object.values(filters).filter(value => value !== null).length;

  const clearFilters = useCallback(() => {
    setFilters({ status: null, type: null, priority: null });
  }, []);

  const handleFilterChange = useCallback((key: string, value: string | null) => {
    setFilters(prev => ({
      ...prev,
      [key]: value,
    }));
  }, []);

  const filteredTestCases = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();

    return testCases.filter((testCase) => {
      const matchesSearch = !query || [
        testCase.title,
        testCase.description,
        ...(testCase.tags || []),
      ].some(value => value?.toLowerCase().includes(query));
      const matchesStatus = !filters.status || testCase.status === filters.status;
      const matchesType = !filters.type || testCase.type === filters.type;
      const matchesPriority = !filters.priority || testCase.priority === filters.priority;

      return matchesSearch && matchesStatus && matchesType && matchesPriority;
    });
  }, [testCases, searchQuery, filters]);

  const toolbarVisible = testCases.length > 0 || hasActiveFilters || searchQuery.trim().length > 0;

  // Calculate statistics
  const totalTestCases = filteredTestCases.length;
  const activeTestCases = filteredTestCases.filter(tc => tc.status === 'ACTIVE').length;
  const draftTestCases = filteredTestCases.filter(tc => tc.status === 'DRAFT').length;
  const pendingReview = filteredTestCases.filter(tc => tc.status === 'PENDING_APPROVAL').length;
  const approvedTestCases = filteredTestCases.filter(tc => tc.status === 'APPROVED').length;
  const archivedTestCases = filteredTestCases.filter(tc => tc.status === 'ARCHIVED').length;

  // Status distribution
  const statusDistribution = [
    { label: 'Активные', value: activeTestCases, color: '#28a745' },
    { label: 'Черновики', value: draftTestCases, color: '#6c757d' },
    { label: 'На ревью', value: pendingReview, color: '#fd7e14' },
    { label: 'Одобрены', value: approvedTestCases, color: '#20c997' },
    { label: 'Архивированы', value: archivedTestCases, color: '#dc3545' },
  ];

  // Type distribution
  const typeDistribution = [
    {
      label: 'Позитивные',
      value: testCases.filter(tc => tc.type === 'POSITIVE').length,
      color: '#28a745'
    },
    {
      label: 'Негативные',
      value: testCases.filter(tc => tc.type === 'NEGATIVE').length,
      color: '#dc3545'
    },
    {
      label: 'Граничные',
      value: testCases.filter(tc => tc.type === 'EDGE_CASE').length,
      color: '#ffc107'
    },
  ];

  // Priority distribution
  const priorityDistribution = [
    {
      label: 'Высокий',
      value: testCases.filter(tc => tc.priority === 'HIGH').length,
      color: '#dc3545'
    },
    {
      label: 'Средний',
      value: testCases.filter(tc => tc.priority === 'MEDIUM').length,
      color: '#ffc107'
    },
    {
      label: 'Низкий',
      value: testCases.filter(tc => tc.priority === 'LOW').length,
      color: '#28a745'
    },
  ];

  return (
    <div className={styles.dashboard}>
      {/* Main Stats Grid */}
      <div className={styles.statsGrid}>
        <StatCard
          title="Всего тест-кейсов"
          value={totalTestCases}
          icon={<FileText size={24} />}
          color="#007bff"
        />
        <StatCard
          title="Активные"
          value={activeTestCases}
          icon={<PlayCircle size={24} />}
          color="#28a745"
        />
        <StatCard
          title="На ревью"
          value={pendingReview}
          icon={<Clock size={24} />}
          color="#fd7e14"
        />
        <StatCard
          title="Одобрены"
          value={approvedTestCases}
          icon={<CheckCircle size={24} />}
          color="#20c997"
        />
      </div>

      {/* Distribution Charts */}
      <div className={styles.chartsGrid}>
        {/* Status Distribution */}
        <div className={styles.chartCard}>
          <h4 className={styles.chartTitle}>
            <CheckCircle size={18} />
            Распределение по статусам
          </h4>
          <div className={styles.distributionList}>
            {statusDistribution.map(item => (
              <DistributionBar
                key={item.label}
                label={item.label}
                value={item.value}
                total={totalTestCases}
                color={item.color}
              />
            ))}
          </div>
        </div>

        {/* Type Distribution */}
        <div className={styles.chartCard}>
          <h4 className={styles.chartTitle}>
            <AlertCircle size={18} />
            Распределение по типам
          </h4>
          <div className={styles.distributionList}>
            {typeDistribution.map(item => (
              <DistributionBar
                key={item.label}
                label={item.label}
                value={item.value}
                total={totalTestCases}
                color={item.color}
              />
            ))}
          </div>
        </div>

        {/* Priority Distribution */}
        <div className={styles.chartCard}>
          <h4 className={styles.chartTitle}>
            <AlertCircle size={18} />
            Распределение по приоритету
          </h4>
          <div className={styles.distributionList}>
            {priorityDistribution.map(item => (
              <DistributionBar
                key={item.label}
                label={item.label}
                value={item.value}
                total={totalTestCases}
                color={item.color}
              />
            ))}
          </div>
        </div>
      </div>

    </div>
  );
};
