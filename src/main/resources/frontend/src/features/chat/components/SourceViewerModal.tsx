import React, { FC } from 'react';
import { SourceCitation } from '../../../types';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from './CodeBlock';

interface SourceViewerModalProps {
  isOpen: boolean;
  onClose: () => void;
  source: SourceCitation | null;
}

export const SourceViewerModal: FC<SourceViewerModalProps> = ({ isOpen, onClose, source }) => {
  if (!source) return null;

  return (
    <Modal isOpen={isOpen} onClose={onClose} title={source.sourceName}>
      <CodeBlock language="text">{source.textSnippet}</CodeBlock>
    </Modal>
  );
};
