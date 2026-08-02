import React, { useState, useEffect } from 'react';
import { promptAction } from '@/components/confirmation/confirmAction';
import { agentCollaborationApi } from '../api/agentCollaborationApi';
import {
  CollaborationDashboard as CollaborationDashboardType,
  AgentDelegation,
  AgentApprovalWorkflow,
  CollaborationTimelineEvent,
  AgentRoleLabels,
  WorkflowTypeLabels,
  WorkflowStatusLabels,
  DelegationStatusLabels,
  CollaborationEventTypeLabels,
} from '../types';

interface CollaborationDashboardProps {
  projectId: string;
}

export const CollaborationDashboard: React.FC<CollaborationDashboardProps> = ({ projectId }) => {
  const [dashboard, setDashboard] = useState<CollaborationDashboardType | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<'overview' | 'delegations' | 'approvals' | 'timeline'>('overview');

  useEffect(() => {
    loadDashboard();
  }, [projectId]);

  const loadDashboard = async () => {
    try {
      setLoading(true);
      const data = await agentCollaborationApi.getCollaborationDashboard(projectId);
      setDashboard(data as CollaborationDashboardType);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Не удалось загрузить дашборд');
    } finally {
      setLoading(false);
    }
  };

  if (loading) {
    return (
      <div className="collaboration-dashboard loading">
        <div className="spinner"></div>
        <p>Загрузка дашборда совместной работы...</p>
      </div>
    );
  }

  if (error) {
    return (
      <div className="collaboration-dashboard error">
        <p>Ошибка: {error}</p>
        <button onClick={loadDashboard}>Повторить</button>
      </div>
    );
  }

  return (
    <div className="collaboration-dashboard">
      <div className="dashboard-header">
        <h2>Совместная работа агентов</h2>
        <button onClick={loadDashboard} className="refresh-btn">
          Обновить
        </button>
      </div>

      <div className="dashboard-tabs">
        <button
          className={`tab ${activeTab === 'overview' ? 'active' : ''}`}
          onClick={() => setActiveTab('overview')}
        >
          Обзор
        </button>
        <button
          className={`tab ${activeTab === 'delegations' ? 'active' : ''}`}
          onClick={() => setActiveTab('delegations')}
        >
          Делегации
        </button>
        <button
          className={`tab ${activeTab === 'approvals' ? 'active' : ''}`}
          onClick={() => setActiveTab('approvals')}
        >
          Утверждения
        </button>
        <button
          className={`tab ${activeTab === 'timeline' ? 'active' : ''}`}
          onClick={() => setActiveTab('timeline')}
        >
          Timeline
        </button>
      </div>

      {activeTab === 'overview' && dashboard && (
        <div className="dashboard-overview">
          <div className="stat-cards">
            <div className="stat-card">
              <h3>Активные связи</h3>
              <p className="stat-value">{dashboard.activeMappings || 0}</p>
            </div>
            <div className="stat-card pending">
              <h3>Ожидающие делегации</h3>
              <p className="stat-value">{dashboard.pendingDelegations || 0}</p>
            </div>
            <div className="stat-card approval">
              <h3>Ожидающие утверждения</h3>
              <p className="stat-value">{dashboard.pendingApprovals || 0}</p>
            </div>
          </div>

          <div className="top-contributors">
            <h3>Топ участники</h3>
            {dashboard.topContributors && dashboard.topContributors.length > 0 ? (
              <ul>
                {dashboard.topContributors.map((contributor, index) => (
                  <li key={index}>
                    <span className="agent-name">{contributor.agentName}</span>
                    <span className="task-count">{contributor.taskCount} задач</span>
                    <span className="success-rate">{Math.round(contributor.successRate * 100)}%</span>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="empty">Нет данных о участниках</p>
            )}
          </div>
        </div>
      )}

      {activeTab === 'delegations' && (
        <DelegationsPanel projectId={projectId} />
      )}

      {activeTab === 'approvals' && (
        <ApprovalsPanel projectId={projectId} />
      )}

      {activeTab === 'timeline' && (
        <TimelinePanel projectId={projectId} />
      )}
    </div>
  );
};

// ==================== Delegations Panel ====================

const DelegationsPanel: React.FC<{ projectId: string }> = ({ projectId }) => {
  const [delegations, setDelegations] = useState<AgentDelegation[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    loadDelegations();
  }, [projectId]);

  const loadDelegations = async () => {
    try {
      const data = await agentCollaborationApi.getDelegations({});
      setDelegations(data);
    } catch (err) {
      console.error('Не удалось загрузить делегирования:', err);
    } finally {
      setLoading(false);
    }
  };

  const handleAccept = async (id: string) => {
    try {
      await agentCollaborationApi.acceptDelegation(id);
      loadDelegations();
    } catch (err) {
      console.error('Не удалось принять делегирование:', err);
    }
  };

  const handleReject = async (id: string) => {
    const reason = await promptAction({
      title: 'Отклонить делегирование',
      inputLabel: 'Причина отклонения',
      confirmLabel: 'Отклонить',
      tone: 'danger',
      multiline: true,
    });
    if (reason) {
      try {
        await agentCollaborationApi.rejectDelegation(id, reason);
        loadDelegations();
      } catch (err) {
        console.error('Не удалось отклонить делегирование:', err);
      }
    }
  };

  if (loading) return <div className="loading">Загрузка делегаций...</div>;

  return (
    <div className="delegations-panel">
      <h3>Делегации задач</h3>
      {delegations.length > 0 ? (
        <div className="delegations-list">
          {delegations.map((delegation) => (
            <div key={delegation.id} className="delegation-card">
              <div className="delegation-header">
                <span className="delegator">{delegation.delegatorAgent}</span>
                <span className="arrow">→</span>
                <span className="delegate">{delegation.delegateAgent}</span>
              </div>
              <div className="delegation-body">
                <p className="task-type">{delegation.taskType}</p>
                <p className="task-description">{delegation.taskDescription}</p>
                <span className={`status ${delegation.status.toLowerCase()}`}>
                  {DelegationStatusLabels[delegation.status as keyof typeof DelegationStatusLabels] || delegation.status}
                </span>
              </div>
              {delegation.status === 'PENDING' && (
                <div className="delegation-actions">
                  <button onClick={() => handleAccept(delegation.id)} className="accept-btn">
                    Принять
                  </button>
                  <button onClick={() => handleReject(delegation.id)} className="reject-btn">
                    Отклонить
                  </button>
                </div>
              )}
            </div>
          ))}
        </div>
      ) : (
        <p className="empty">Нет делегаций</p>
      )}
    </div>
  );
};

// ==================== Approvals Panel ====================

const ApprovalsPanel: React.FC<{ projectId: string }> = ({ projectId }) => {
  const [workflows, setWorkflows] = useState<AgentApprovalWorkflow[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    loadWorkflows();
  }, [projectId]);

  const loadWorkflows = async () => {
    try {
      const data = await agentCollaborationApi.getApprovalWorkflows({ projectId });
      setWorkflows(data);
    } catch (err) {
      console.error('Не удалось загрузить рабочие процессы:', err);
    } finally {
      setLoading(false);
    }
  };

  const handleApprove = async (id: string) => {
    const notes = await promptAction({
      title: 'Согласовать workflow',
      inputLabel: 'Комментарий (опционально)',
      confirmLabel: 'Согласовать',
      multiline: true,
    });
    if (notes === null) {
      return;
    }
    try {
      await agentCollaborationApi.approveWorkflow(id, notes || undefined);
      loadWorkflows();
    } catch (err) {
      console.error('Не удалось согласовать рабочий процесс:', err);
    }
  };

  const handleReject = async (id: string) => {
    const reason = await promptAction({
      title: 'Отклонить workflow',
      inputLabel: 'Причина отклонения',
      confirmLabel: 'Отклонить',
      tone: 'danger',
      multiline: true,
    });
    if (reason) {
      try {
        await agentCollaborationApi.rejectWorkflow(id, reason);
        loadWorkflows();
      } catch (err) {
        console.error('Не удалось отклонить рабочий процесс:', err);
      }
    }
  };

  if (loading) return <div className="loading">Загрузка workflow...</div>;

  return (
    <div className="approvals-panel">
      <h3>Workflow утверждения</h3>
      {workflows.length > 0 ? (
        <div className="workflows-list">
          {workflows.map((workflow) => (
            <div key={workflow.id} className="workflow-card">
              <div className="workflow-header">
                <span className="workflow-type">
                  {WorkflowTypeLabels[workflow.workflowType as keyof typeof WorkflowTypeLabels] || workflow.workflowType}
                </span>
                <span className={`status ${workflow.status.toLowerCase()}`}>
                  {WorkflowStatusLabels[workflow.status as keyof typeof WorkflowStatusLabels] || workflow.status}
                </span>
              </div>
              <div className="workflow-body">
                <p className="requesting-agent">От: {workflow.requestingAgent}</p>
                {workflow.approvingAgent && (
                  <p className="approving-agent">Кому: {workflow.approvingAgent}</p>
                )}
              </div>
              {workflow.status === 'PENDING' && (
                <div className="workflow-actions">
                  <button onClick={() => handleApprove(workflow.id)} className="approve-btn">
                    Утвердить
                  </button>
                  <button onClick={() => handleReject(workflow.id)} className="reject-btn">
                    Отклонить
                  </button>
                </div>
              )}
            </div>
          ))}
        </div>
      ) : (
        <p className="empty">Нет workflow</p>
      )}
    </div>
  );
};

// ==================== Timeline Panel ====================

const TimelinePanel: React.FC<{ projectId: string }> = ({ projectId }) => {
  const [events, setEvents] = useState<CollaborationTimelineEvent[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    loadTimeline();
  }, [projectId]);

  const loadTimeline = async () => {
    try {
      const data = await agentCollaborationApi.getProjectTimeline(projectId);
      setEvents(data);
    } catch (err) {
      console.error('Не удалось загрузить ленту событий:', err);
    } finally {
      setLoading(false);
    }
  };

  if (loading) return <div className="loading">Загрузка timeline...</div>;

  return (
    <div className="timeline-panel">
      <h3>Timeline событий</h3>
      {events.length > 0 ? (
        <div className="timeline-list">
          {events.map((event) => (
            <div key={event.id} className="timeline-event">
              <div className="event-time">
                {new Date(event.createdAt).toLocaleString('ru-RU')}
              </div>
              <div className="event-content">
                <span className="event-agent">{event.agentName}</span>
                <span className="event-action">
                  {CollaborationEventTypeLabels[event.eventType as keyof typeof CollaborationEventTypeLabels] || event.eventType}
                </span>
                {event.description && <p className="event-description">{event.description}</p>}
              </div>
            </div>
          ))}
        </div>
      ) : (
        <p className="empty">Нет событий</p>
      )}
    </div>
  );
};

export default CollaborationDashboard;
