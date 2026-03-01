import React from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  FileText, CheckCircle, Clock, AlertTriangle,
  TrendingUp, TrendingDown, Minus, Loader2
} from 'lucide-react';
import { ProjectAnalytics, SummaryStats } from '../types';
import * as api from '../api/testCaseExtendedApi';
import styles from './ProjectAnalyticsDashboard.module.css';

interface ProjectAnalyticsDashboardProps {
  projectId: string;
}

export const ProjectAnalyticsDashboard: React.FC<ProjectAnalyticsDashboardProps> = ({
  projectId
}) => {
  const { data: analytics, isLoading, error } = useQuery({
    queryKey: ['projectAnalytics', projectId],
    queryFn: () => api.getProjectAnalytics(projectId)
  });

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 size={32} className={styles.spinner} />
        <span>Загрузка аналитики...</span>
      </div>
    );
  }

  if (error || !analytics) {
    return (
      <div className={styles.error}>
        <AlertTriangle size={24} />
        <span>Не удалось загрузить аналитику</span>
      </div>
    );
  }

  return (
    <div className={styles.dashboard}>
      <h2 className={styles.title}>Аналитика проекта</h2>
      
      {/* Overview Cards */}
      <div className={styles.cards}>
        <StatCard
          icon={<FileText size={24} />}
          label="Всего тест-кейсов"
          value={analytics.totalTestCases}
          color="#6366f1"
        />
        <StatCard
          icon={<CheckCircle size={24} />}
          label="Активных"
          value={analytics.activeTestCases}
          color="#28a745"
        />
        <StatCard
          icon={<Clock size={24} />}
          label="Черновиков"
          value={analytics.draftTestCases}
          color="#ffc107"
        />
        <StatCard
          icon={<AlertTriangle size={24} />}
          label="Flaky тестов"
          value={analytics.flakyTestsCount}
          color="#dc3545"
        />
      </div>

      {/* Progress Bars */}
      <div className={styles.section}>
        <h3 className={styles.sectionTitle}>Распределение по статусам</h3>
        <div className={styles.progressBars}>
          {analytics.statusDistribution.map((item) => (
            <ProgressBar
              key={item.status}
              label={getStatusLabel(item.status)}
              value={item.count}
              max={analytics.totalTestCases}
              color={getStatusColor(item.status)}
            />
          ))}
        </div>
      </div>

      {/* Priority Distribution */}
      <div className={styles.section}>
        <h3 className={styles.sectionTitle}>Распределение по приоритетам</h3>
        <div className={styles.progressBars}>
          {analytics.priorityDistribution.map((item) => (
            <ProgressBar
              key={item.priority}
              label={getPriorityLabel(item.priority)}
              value={item.count}
              max={analytics.totalTestCases}
              color={getPriorityColor(item.priority)}
            />
          ))}
        </div>
      </div>

      {/* Additional Stats */}
      <div className={styles.statsGrid}>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Средний Pass Rate</span>
          <span className={styles.statValue}>
            {analytics.avgPassRate.toFixed(1)}%
          </span>
        </div>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Автоматизированных</span>
          <span className={styles.statValue}>
            {analytics.automatedTestCases} ({getPercentage(analytics.automatedTestCases, analytics.totalTestCases)}%)
          </span>
        </div>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Всего прогонов</span>
          <span className={styles.statValue}>{analytics.totalRuns}</span>
        </div>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Тест-сьютов</span>
          <span className={styles.statValue}>{analytics.totalSuites}</span>
        </div>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Открытых дефектов</span>
          <span className={styles.statValue}>{analytics.openDefects}</span>
        </div>
        <div className={styles.statItem}>
          <span className={styles.statLabel}>Устаревших тестов</span>
          <span className={styles.statValue}>{analytics.staleTestsCount}</span>
        </div>
      </div>
    </div>
  );
};

// Helper Components
interface StatCardProps {
  icon: React.ReactNode;
  label: string;
  value: number;
  color: string;
}

const StatCard: React.FC<StatCardProps> = ({ icon, label, value, color }) => (
  <div className={styles.card}>
    <div className={styles.cardIcon} style={{ color }}>
      {icon}
    </div>
    <div className={styles.cardContent}>
      <span className={styles.cardValue}>{value}</span>
      <span className={styles.cardLabel}>{label}</span>
    </div>
  </div>
);

interface ProgressBarProps {
  label: string;
  value: number;
  max: number;
  color: string;
}

const ProgressBar: React.FC<ProgressBarProps> = ({ label, value, max, color }) => {
  const percentage = max > 0 ? (value / max) * 100 : 0;
  
  return (
    <div className={styles.progressBarItem}>
      <div className={styles.progressBarHeader}>
        <span className={styles.progressBarLabel}>{label}</span>
        <span className={styles.progressBarValue}>{value}</span>
      </div>
      <div className={styles.progressBarTrack}>
        <div 
          className={styles.progressBarFill}
          style={{ width: `${percentage}%`, backgroundColor: color }}
        />
      </div>
    </div>
  );
};

// Helper Functions
function getStatusLabel(status: string): string {
  const labels: Record<string, string> = {
    'DRAFT': 'Черновики',
    'ACTIVE': 'Активные',
    'ARCHIVED': 'Архивные',
    'PENDING_APPROVAL': 'На ревью',
    'APPROVED': 'Одобренные'
  };
  return labels[status] || status;
}

function getStatusColor(status: string): string {
  const colors: Record<string, string> = {
    'DRAFT': '#6c757d',
    'ACTIVE': '#28a745',
    'ARCHIVED': '#adb5bd',
    'PENDING_APPROVAL': '#fd7e14',
    'APPROVED': '#17a2b8'
  };
  return colors[status] || '#6c757d';
}

function getPriorityLabel(priority: string): string {
  const labels: Record<string, string> = {
    'HIGH': 'Высокий',
    'MEDIUM': 'Средний',
    'LOW': 'Низкий'
  };
  return labels[priority] || priority;
}

function getPriorityColor(priority: string): string {
  const colors: Record<string, string> = {
    'HIGH': '#dc3545',
    'MEDIUM': '#ffc107',
    'LOW': '#28a745'
  };
  return colors[priority] || '#6c757d';
}

function getPercentage(value: number, total: number): number {
  if (total === 0) return 0;
  return Math.round((value / total) * 100);
}

export default ProjectAnalyticsDashboard;