import React, { useState, useEffect } from 'react';
import { agentCollaborationApi } from '../api/agentCollaborationApi';
import {
  AgentTestCaseMapping,
  CreateAgentMappingRequest,
  AgentRoleType,
  AgentRoleLabels,
} from '../types';
import { Heading } from '../../../components/elements';
import { confirmAction } from '@/components/confirmation/confirmAction';

interface AssignAgentsPanelProps {
  testCaseId?: string;
  projectId?: string;
  onClose?: () => void;
}

export const AssignAgentsPanel: React.FC<AssignAgentsPanelProps> = ({ 
  testCaseId, 
  projectId,
  onClose 
}) => {
  const [mappings, setMappings] = useState<AgentTestCaseMapping[]>([]);
  const [availableAgents, setAvailableAgents] = useState<string[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [selectedAgent, setSelectedAgent] = useState('');
  const [selectedRole, setSelectedRole] = useState<AgentRoleType>('CONTRIBUTOR');

  useEffect(() => {
    loadData();
  }, [testCaseId, projectId]);

  const loadData = async () => {
    try {
      setLoading(true);
      const [mappingsData, agentsData] = await Promise.all([
        agentCollaborationApi.getAgentMappings({
          testCaseId,
          projectId
        }),
        agentCollaborationApi.getActiveAgents()
      ]);
      setMappings(mappingsData);
      setAvailableAgents(agentsData);
    } catch (err) {
      console.error('Не удалось загрузить данные:', err);
    } finally {
      setLoading(false);
    }
  };

  const handleAssign = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedAgent || !projectId) return;

    try {
      const request: CreateAgentMappingRequest = {
        agentName: selectedAgent,
        role: selectedRole,
        projectId,
        testCaseId,
        isActive: true,
        autoAssigned: false
      };
      await agentCollaborationApi.createAgentMapping(request);
      setShowForm(false);
      setSelectedAgent('');
      setSelectedRole('CONTRIBUTOR');
      loadData();
    } catch (err) {
      console.error('Не удалось назначить агента:', err);
    }
  };

  const handleRemove = async (id: string) => {
    if (!await confirmAction('Вы уверены, что хотите удалить назначение?')) return;
    
    try {
      await agentCollaborationApi.deleteAgentMapping(id);
      loadData();
    } catch (err) {
      console.error('Не удалось снять назначение агента:', err);
    }
  };

  const availableToAssign = availableAgents.filter(
    agent => !mappings.some(m => m.agentName === agent && m.isActive)
  );

  if (loading) {
    return (
      <div className="assign-agents-panel loading">
        <div className="spinner"></div>
        <p>Загрузка...</p>
      </div>
    );
  }

  return (
    <div className="assign-agents-panel">
      <div className="panel-header">
        <Heading level={3}>Назначение агентов</Heading>
        <div className="header-actions">
          <button 
            onClick={() => setShowForm(!showForm)} 
            className="add-btn"
            disabled={availableToAssign.length === 0}
          >
            + Добавить агента
          </button>
          {onClose && (
            <button onClick={onClose} className="close-btn">✕</button>
          )}
        </div>
      </div>

      {showForm && (
        <form onSubmit={handleAssign} className="assign-form">
          <div className="form-group">
            <label>Агент:</label>
            <select 
              value={selectedAgent} 
              onChange={(e) => setSelectedAgent(e.target.value)}
              required
            >
              <option value="">Выберите агента</option>
              {availableToAssign.map(agent => (
                <option key={agent} value={agent}>{agent}</option>
              ))}
            </select>
          </div>
          <div className="form-group">
            <label>Роль:</label>
            <select 
              value={selectedRole} 
              onChange={(e) => setSelectedRole(e.target.value as AgentRoleType)}
            >
              <option value="OWNER">Владелец</option>
              <option value="CONTRIBUTOR">Участник</option>
              <option value="REVIEWER">Ревьюер</option>
              <option value="OBSERVER">Наблюдатель</option>
              <option value="DELEGATE">Делегат</option>
            </select>
          </div>
          <div className="form-actions">
            <button type="submit" className="submit-btn">Назначить</button>
            <button 
              type="button" 
              onClick={() => setShowForm(false)}
              className="cancel-btn"
            >
              Отмена
            </button>
          </div>
        </form>
      )}

      <div className="mappings-list">
        {mappings.length > 0 ? (
          mappings.map((mapping) => (
            <div 
              key={mapping.id} 
              className={`mapping-card ${mapping.isActive ? 'active' : 'inactive'}`}
            >
              <div className="mapping-info">
                <span className="agent-name">{mapping.agentName}</span>
                <span className={`role-badge ${mapping.role.toLowerCase()}`}>
                  {AgentRoleLabels[mapping.role as keyof typeof AgentRoleLabels] || mapping.role}
                </span>
              </div>
              <div className="mapping-meta">
                <span className="assigned-at">
                  Назначен: {new Date(mapping.assignedAt).toLocaleDateString('ru-RU')}
                </span>
                {mapping.autoAssigned && (
                  <span className="auto-badge">Авто</span>
                )}
              </div>
              <button 
                onClick={() => handleRemove(mapping.id)}
                className="remove-btn"
                title="Удалить назначение"
              >
                ✕
              </button>
            </div>
          ))
        ) : (
          <p className="empty-message">Нет назначенных агентов</p>
        )}
      </div>

      {availableToAssign.length === 0 && mappings.length > 0 && (
        <p className="all-assigned">Все агенты уже назначены</p>
      )}
    </div>
  );
};

export default AssignAgentsPanel;
