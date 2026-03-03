import React from 'react';
import { ConversationalDataGenerator } from './ConversationalDataGenerator';
import styles from './ConversationalDataModal.module.css';

interface ConversationalDataModalProps {
  isOpen: boolean;
  onClose: () => void;
  projectId?: string;
  testCaseId?: string;
  onDataGenerated?: (data: Record<string, unknown>[]) => void;
}

export const ConversationalDataModal: React.FC<ConversationalDataModalProps> = ({
  isOpen,
  onClose,
  projectId,
  testCaseId,
  onDataGenerated
}) => {
  if (!isOpen) return null;

  const handleDataGenerated = (data: Record<string, unknown>[]) => {
    onDataGenerated?.(data);
  };

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        <ConversationalDataGenerator
          projectId={projectId}
          testCaseId={testCaseId}
          onDataGenerated={handleDataGenerated}
          onClose={onClose}
        />
      </div>
    </div>
  );
};

export default ConversationalDataModal;