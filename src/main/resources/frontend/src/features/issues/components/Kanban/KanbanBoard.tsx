import React, { useMemo } from 'react';
import {
  DndContext,
  DragOverlay,
  closestCorners,
  KeyboardSensor,
  PointerSensor,
  useSensor,
  useSensors,
  DragStartEvent,
  DragEndEvent,
  DragOverEvent
} from '@dnd-kit/core';
import {
  SortableContext,
  sortableKeyboardCoordinates,
  verticalListSortingStrategy
} from '@dnd-kit/sortable';
import { useIssuesStore } from '../../store/useIssuesStore';
import { IssueResponse, IssueStatus } from '../../types';
import { KanbanColumn } from './KanbanColumn';
import { KanbanCard } from './KanbanCard';
import styles from './KanbanBoard.module.css';

const KANBAN_COLUMNS: IssueStatus[] = [
  IssueStatus.OPEN,
  IssueStatus.IN_PROGRESS,
  IssueStatus.IN_REVIEW,
  IssueStatus.RESOLVED,
  IssueStatus.CLOSED,
  IssueStatus.BLOCKED,
  IssueStatus.REJECTED
];

const COLUMN_LABELS: Record<IssueStatus, string> = {
  [IssueStatus.OPEN]: 'Открыто',
  [IssueStatus.IN_PROGRESS]: 'В работе',
  [IssueStatus.IN_REVIEW]: 'На проверке',
  [IssueStatus.RESOLVED]: 'Решено',
  [IssueStatus.CLOSED]: 'Закрыто',
  [IssueStatus.BLOCKED]: 'Заблокировано',
  [IssueStatus.REJECTED]: 'Отклонено'
};

const COLUMN_COLORS: Record<IssueStatus, string> = {
  [IssueStatus.OPEN]: '#3b82f6',
  [IssueStatus.IN_PROGRESS]: '#f59e0b',
  [IssueStatus.IN_REVIEW]: '#8b5cf6',
  [IssueStatus.RESOLVED]: '#10b981',
  [IssueStatus.CLOSED]: '#6b7280',
  [IssueStatus.BLOCKED]: '#ef4444',
  [IssueStatus.REJECTED]: '#dc2626'
};

interface KanbanBoardProps {
  onEditIssue: (issueId: string) => void;
}

export const KanbanBoard: React.FC<KanbanBoardProps> = ({ onEditIssue }) => {
  const issues = useIssuesStore(state => state.issues);
  const updateIssue = useIssuesStore(state => state.updateIssue);

  const sensors = useSensors(
    useSensor(PointerSensor, {
      activationConstraint: {
        distance: 8
      }
    }),
    useSensor(KeyboardSensor, {
      coordinateGetter: sortableKeyboardCoordinates
    })
  );

  const [activeId, setActiveId] = React.useState<string | null>(null);

  const issuesByStatus = useMemo(() => {
    const grouped: Record<IssueStatus, IssueResponse[]> = {
      [IssueStatus.OPEN]: [],
      [IssueStatus.IN_PROGRESS]: [],
      [IssueStatus.IN_REVIEW]: [],
      [IssueStatus.RESOLVED]: [],
      [IssueStatus.CLOSED]: [],
      [IssueStatus.BLOCKED]: [],
      [IssueStatus.REJECTED]: []
    };

    issues?.forEach(issue => {
      if (grouped[issue.status]) {
        grouped[issue.status].push(issue);
      }
    });

    return grouped;
  }, [issues]);

  const activeIssue = useMemo(() => {
    if (!activeId) return null;
    return issues?.find(i => i.id === activeId) || null;
  }, [activeId, issues]);

  const handleDragStart = (event: DragStartEvent) => {
    setActiveId(event.active.id as string);
  };

  const handleDragEnd = async (event: DragEndEvent) => {
    const { active, over } = event;

    if (!over) {
      setActiveId(null);
      return;
    }

    const activeIssueId = active.id as string;
    const overId = over.id as string;

    let newStatus: IssueStatus | null = null;

    if (KANBAN_COLUMNS.includes(overId as IssueStatus)) {
      newStatus = overId as IssueStatus;
    } else {
      const overIssue = issues?.find(i => i.id === overId);
      if (overIssue) {
        newStatus = overIssue.status;
      }
    }

    if (newStatus) {
      const currentIssue = issues?.find(i => i.id === activeIssueId);
      if (currentIssue && currentIssue.status !== newStatus) {
        try {
          await updateIssue(activeIssueId, { status: newStatus });
        } catch (err) {
          console.error('Failed to update issue status:', err);
        }
      }
    }

    setActiveId(null);
  };

  const handleDragOver = (event: DragOverEvent) => {
    
  };

  return (
    <DndContext
      sensors={sensors}
      collisionDetection={closestCorners}
      onDragStart={handleDragStart}
      onDragEnd={handleDragEnd}
      onDragOver={handleDragOver}
    >
      <div className={styles.board}>
        {KANBAN_COLUMNS.map(status => (
          <KanbanColumn
            key={status}
            id={status}
            title={COLUMN_LABELS[status]}
            color={COLUMN_COLORS[status]}
            issues={issuesByStatus[status]}
            onEditIssue={onEditIssue}
          />
        ))}
      </div>

      <DragOverlay>
        {activeIssue ? (
          <KanbanCard
            issue={activeIssue}
            onEditIssue={onEditIssue}
            isDragging
          />
        ) : null}
      </DragOverlay>
    </DndContext>
  );
};