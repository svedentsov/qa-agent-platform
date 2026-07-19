import React, { FC } from 'react';
import { SourceCitation } from '../../../types';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from './CodeBlock';
import { abbreviatedIdentity, sourceCitationIdentity } from './sourceCitationIdentity';

interface SourceViewerModalProps {
  isOpen: boolean;
  onClose: () => void;
  source: SourceCitation | null;
}

export const SourceViewerModal: FC<SourceViewerModalProps> = ({ isOpen, onClose, source }) => {
  if (!source) return null;
  const identity = sourceCitationIdentity(source);

  return (
    <Modal isOpen={isOpen} onClose={onClose} title={source.sourceName}>
      {(identity.sourceId || identity.versionId || identity.contentHash) && (
        <dl aria-label="Проверяемая provenance источника">
          {identity.sourceId && <><dt>Source ID</dt><dd>{identity.sourceId}</dd></>}
          {identity.versionId && <><dt>Version ID</dt><dd>{identity.versionId}</dd></>}
          {identity.contentHash && <><dt>Content hash</dt><dd title={identity.contentHash}>{abbreviatedIdentity(identity.contentHash)}</dd></>}
        </dl>
      )}
      <CodeBlock language="text">{source.textSnippet}</CodeBlock>
    </Modal>
  );
};
