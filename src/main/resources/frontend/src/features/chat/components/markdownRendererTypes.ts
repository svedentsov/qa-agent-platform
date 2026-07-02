import type { SourceCitation } from '../../../types';

export interface MarkdownRendererProps {
  content: string;
  className?: string;
  highlightTerm?: string;
  sources?: SourceCitation[];
  onViewSource?: (source: SourceCitation) => void;
  fallbackContent?: string;
  isNested?: boolean;
}

export interface MarkdownRendererOptions {
  highlightTerm: string;
  sources?: SourceCitation[];
  onViewSource?: (source: SourceCitation) => void;
}
