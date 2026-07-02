import React, { FC, useState, useEffect } from 'react';
import { 
    Plus, Trash2, GripVertical, Save, X, ChevronDown, ChevronUp,
    ArrowRight, Copy, FileText
} from 'lucide-react';
import type { AgentDefinition } from '../../agents/types';
import type {
    AgentConfig,
    CustomPipeline,
    PipelineStage,
    PipelineStageConfig,
} from '../types/pipelineApiTypes';
import { api } from '../../../api';
import { PipelineGraph } from './PipelineGraph';
import styles from './PipelineBuilder.module.css';

interface PipelineBuilderProps {
    editingPipeline?: CustomPipeline | null;
    onSave: (pipeline: CustomPipeline) => void;
    onCancel: () => void;
}

const createEmptyStage = (order: number): PipelineStageConfig => ({
    order,
    agents: [],
    parallel: false
});

const createEmptyAgent = (name: string = ''): AgentConfig => ({
    agentName: name,
    description: '',
    required: true
});

export const PipelineBuilder: FC<PipelineBuilderProps> = ({ 
    editingPipeline, 
    onSave, 
    onCancel 
}) => {
    const [name, setName] = useState(editingPipeline?.name || '');
    const [description, setDescription] = useState(editingPipeline?.description || '');
    const [stages, setStages] = useState<PipelineStageConfig[]>(
        editingPipeline?.stages || [createEmptyStage(0)]
    );
    const [tags, setTags] = useState<string[]>(editingPipeline?.tags || []);
    const [isTemplate, setIsTemplate] = useState(editingPipeline?.isTemplate || false);
    const [agents, setAgents] = useState<AgentDefinition[]>([]);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState<string | null>(null);

    useEffect(() => {
        api.getAgents().then(setAgents).catch(console.error);
    }, []);

    const addStage = () => {
        setStages([...stages, createEmptyStage(stages.length)]);
    };

    const removeStage = (index: number) => {
        if (stages.length > 1) {
            setStages(stages.filter((_, i) => i !== index).map((s, i) => ({ ...s, order: i })));
        }
    };

    const moveStage = (index: number, direction: 'up' | 'down') => {
        const newStages = [...stages];
        const newIndex = direction === 'up' ? index - 1 : index + 1;
        if (newIndex < 0 || newIndex >= stages.length) return;
        [newStages[index], newStages[newIndex]] = [newStages[newIndex], newStages[index]];
        setStages(newStages.map((s, i) => ({ ...s, order: i })));
    };

    const updateStage = (index: number, updates: Partial<PipelineStageConfig>) => {
        setStages(stages.map((s, i) => i === index ? { ...s, ...updates } : s));
    };

    const addAgentToStage = (stageIndex: number, agentName: string) => {
        if (!agentName) return;
        const stage = stages[stageIndex];
        if (stage.agents.some(a => a.agentName === agentName)) return;
        
        const agent = agents.find(a => a.name === agentName);
        const newAgent = createEmptyAgent(agentName);
        newAgent.description = agent?.description;
        
        updateStage(stageIndex, {
            agents: [...stage.agents, newAgent]
        });
    };

    const removeAgentFromStage = (stageIndex: number, agentIndex: number) => {
        const stage = stages[stageIndex];
        updateStage(stageIndex, {
            agents: stage.agents.filter((_, i) => i !== agentIndex)
        });
    };

    const handleSave = async () => {
        setError(null);
        
        if (!name.trim()) {
            setError('Введите название пайплайна');
            return;
        }
        
        if (stages.some(s => s.agents.length === 0)) {
            setError('Каждый этап должен содержать хотя бы одного агента');
            return;
        }

        setLoading(true);
        try {
            const pipeline: Partial<CustomPipeline> = {
                name: name.trim(),
                description: description.trim(),
                stages,
                isTemplate,
                tags
            };

            let result: CustomPipeline;
            if (editingPipeline?.id) {
                result = await api.updateCustomPipeline(editingPipeline.id, pipeline);
            } else {
                result = await api.createCustomPipeline(pipeline);
            }
            onSave(result);
        } catch (error) {
            setError(error instanceof Error && error.message ? error.message : 'Ошибка сохранения');
        } finally {
            setLoading(false);
        }
    };

    // Convert to PipelineStage[] for preview
    const previewStages: PipelineStage[] = stages.map(s => ({
        agents: s.agents.map(a => a.agentName),
        parallel: s.parallel
    }));

    return (
        <div className={styles.builder}>
            <div className={styles.header}>
                <h3 className={styles.title}>
                    {editingPipeline ? 'Редактирование пайплайна' : 'Создание пайплайна'}
                </h3>
                <div className={styles.actions}>
                    <button 
                        className={styles.cancelButton} 
                        onClick={onCancel}
                        disabled={loading}
                    >
                        <X size={16} />
                        Отмена
                    </button>
                    <button 
                        className={styles.saveButton} 
                        onClick={handleSave}
                        disabled={loading}
                    >
                        <Save size={16} />
                        {loading ? 'Сохранение...' : 'Сохранить'}
                    </button>
                </div>
            </div>

            {error && (
                <div className={styles.error}>
                    {error}
                </div>
            )}

            <div className={styles.content}>
                {/* Basic Info */}
                <div className={styles.section}>
                    <div className={styles.sectionTitle}>Основная информация</div>
                    <div className={styles.formRow}>
                        <label className={styles.label}>Название</label>
                        <input
                            type="text"
                            className={styles.input}
                            value={name}
                            onChange={e => setName(e.target.value)}
                            placeholder="my-custom-pipeline"
                        />
                    </div>
                    <div className={styles.formRow}>
                        <label className={styles.label}>Описание</label>
                        <textarea
                            className={styles.textarea}
                            value={description}
                            onChange={e => setDescription(e.target.value)}
                            placeholder="Описание пайплайна..."
                            rows={2}
                        />
                    </div>
                    <div className={styles.formRow}>
                        <label className={styles.checkbox}>
                            <input
                                type="checkbox"
                                checked={isTemplate}
                                onChange={e => setIsTemplate(e.target.checked)}
                            />
                            Сохранить как шаблон
                        </label>
                    </div>
                </div>

                {/* Stages */}
                <div className={styles.section}>
                    <div className={styles.sectionHeader}>
                        <div className={styles.sectionTitle}>Этапы</div>
                        <button className={styles.addButton} onClick={addStage}>
                            <Plus size={14} />
                            Добавить этап
                        </button>
                    </div>

                    <div className={styles.stagesList}>
                        {stages.map((stage, stageIndex) => (
                            <div key={stageIndex} className={styles.stageCard}>
                                <div className={styles.stageHeader}>
                                    <div className={styles.stageInfo}>
                                        <GripVertical size={14} className={styles.dragIcon} />
                                        <span className={styles.stageNumber}>Этап {stageIndex + 1}</span>
                                    </div>
                                    <div className={styles.stageControls}>
                                        <button
                                            className={styles.moveButton}
                                            onClick={() => moveStage(stageIndex, 'up')}
                                            disabled={stageIndex === 0}
                                        >
                                            <ChevronUp size={14} />
                                        </button>
                                        <button
                                            className={styles.moveButton}
                                            onClick={() => moveStage(stageIndex, 'down')}
                                            disabled={stageIndex === stages.length - 1}
                                        >
                                            <ChevronDown size={14} />
                                        </button>
                                        <label className={styles.parallelCheckbox}>
                                            <input
                                                type="checkbox"
                                                checked={stage.parallel}
                                                onChange={e => updateStage(stageIndex, { parallel: e.target.checked })}
                                            />
                                            Параллельно
                                        </label>
                                        <button
                                            className={styles.removeButton}
                                            onClick={() => removeStage(stageIndex)}
                                            disabled={stages.length <= 1}
                                        >
                                            <Trash2 size={14} />
                                        </button>
                                    </div>
                                </div>

                                <div className={styles.agentsList}>
                                    {stage.agents.map((agent, agentIndex) => (
                                        <div key={agentIndex} className={styles.agentItem}>
                                            <span className={styles.agentName}>{agent.agentName}</span>
                                            <button
                                                className={styles.removeAgentButton}
                                                onClick={() => removeAgentFromStage(stageIndex, agentIndex)}
                                            >
                                                <X size={12} />
                                            </button>
                                        </div>
                                    ))}
                                    
                                    <select
                                        className={styles.agentSelect}
                                        value=""
                                        onChange={e => addAgentToStage(stageIndex, e.target.value)}
                                    >
                                        <option value="">+ Добавить агента</option>
                                        {agents
                                            .filter(a => !stage.agents.some(sa => sa.agentName === a.name))
                                            .map(a => (
                                                <option key={a.name} value={a.name}>
                                                    {a.name}
                                                </option>
                                            ))
                                        }
                                    </select>
                                </div>
                            </div>
                        ))}
                    </div>
                </div>

                {/* Preview */}
                <div className={styles.section}>
                    <div className={styles.sectionTitle}>Предпросмотр</div>
                    <PipelineGraph stages={previewStages} />
                </div>
            </div>
        </div>
    );
};
