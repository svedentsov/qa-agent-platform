import type { TextMatchTransformer } from '@lexical/markdown';
import {
  $applyNodeReplacement,
  $createParagraphNode,
  $isElementNode,
  $isTextNode,
  DecoratorNode,
  type EditorConfig,
  type LexicalNode,
  type NodeKey,
  type SerializedLexicalNode,
  type Spread,
} from 'lexical';
import { BookOpenText, ExternalLink } from 'lucide-react';
import React, {
  createContext,
  type JSX,
  type PropsWithChildren,
  useContext,
  useId,
  useState,
  useTransition,
} from 'react';

import { FloatingActionGroup } from '../../components/shared/molecules';
import { TableToolbarButton } from '../../components/table-toolbar/atoms/TableToolbarButton';
import {
  evaluatorReferenceDictionaryHref,
  evaluatorReferenceToken,
  formatEvaluatorReferenceEntryCount,
  PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES,
  type PushEvaluatorProjectReferenceType,
  type PushEvaluatorReferencePreview,
} from './pushEvaluatorInstructionAuthoring';
import { PushButton } from './PushQualityPlatformUi';
import styles from './PushEvaluatorReferenceAttachment.module.css';

const REFERENCE_PREVIEW_ROW_LIMIT = 1;
const REFERENCE_MARKER_IMPORT_REGEXP = /\{\{\s*reference:([A-Z][A-Z0-9_]*)\s*\}\}/u;
const REFERENCE_MARKER_REGEXP = /\{\{\s*reference:([A-Z][A-Z0-9_]*)\s*\}\}$/u;
const EMPTY_REFERENCE_PREVIEWS = new Map<
PushEvaluatorProjectReferenceType,
PushEvaluatorReferencePreview
>();
const REFERENCE_FALLBACK_NAMES: Record<
PushEvaluatorProjectReferenceType,
string
> = {
  COUNTRY_POLICY: 'Правила стран',
  HOLIDAY_POLICY: 'Правила праздников',
  LEGAL_REFERENCE: 'Юридические справки',
  EMOJI_COMPATIBILITY_POLICY: 'Совместимость эмодзи',
  PRODUCT_CATALOG: 'Каталог продуктов',
  EDITORIAL_LEXICON: 'Редакционный словарь',
  PAIN_WORD_LIST: 'Нежелательные слова',
  BRAND_DICTIONARY: 'Словарь бренда',
  WORD_REPLACEMENTS: 'Замены слов',
  EXCEPTIONS: 'Исключения',
  EMOJI_ALLOWLIST: 'Разрешённые эмодзи',
};

type PushEvaluatorReferenceAttachmentContextValue = {
  projectId: string;
  previewByType: ReadonlyMap<
  PushEvaluatorProjectReferenceType,
  PushEvaluatorReferencePreview
  >;
};

const PushEvaluatorReferenceAttachmentContext = createContext<
PushEvaluatorReferenceAttachmentContextValue
>({
  projectId: '',
  previewByType: EMPTY_REFERENCE_PREVIEWS,
});

export type PushEvaluatorReferenceAttachmentProviderProps = PropsWithChildren<{
  projectId?: string;
  previewByType?: ReadonlyMap<
  PushEvaluatorProjectReferenceType,
  PushEvaluatorReferencePreview
  >;
}>;

export const PushEvaluatorReferenceAttachmentProvider = ({
  children,
  projectId = '',
  previewByType = EMPTY_REFERENCE_PREVIEWS,
}: PushEvaluatorReferenceAttachmentProviderProps) => (
  <PushEvaluatorReferenceAttachmentContext.Provider value={{
    projectId,
    previewByType,
  }}>
    {children}
  </PushEvaluatorReferenceAttachmentContext.Provider>
);

type SerializedPushEvaluatorReferenceMarkerNode = Spread<
  {
    referenceType: PushEvaluatorProjectReferenceType;
    type: 'push-evaluator-reference-marker';
    version: 1;
  },
  SerializedLexicalNode
>;

export class PushEvaluatorReferenceMarkerNode extends DecoratorNode<JSX.Element> {
  __referenceType: PushEvaluatorProjectReferenceType;

  static getType(): string {
    return 'push-evaluator-reference-marker';
  }

  static clone(
    node: PushEvaluatorReferenceMarkerNode,
  ): PushEvaluatorReferenceMarkerNode {
    return new PushEvaluatorReferenceMarkerNode(
      node.__referenceType,
      node.__key,
    );
  }

  static importJSON(
    serializedNode: SerializedPushEvaluatorReferenceMarkerNode,
  ): PushEvaluatorReferenceMarkerNode {
    return $createPushEvaluatorReferenceMarkerNode(
      serializedNode.referenceType,
    );
  }

  static transform(): (node: LexicalNode) => void {
    return (node) => {
      if (!(node instanceof PushEvaluatorReferenceMarkerNode)) return;
      if (node.getParent()?.getType() !== 'root') return;
      const nextSibling = node.getNextSibling();
      if (nextSibling !== null
        && !(nextSibling instanceof PushEvaluatorReferenceMarkerNode)) return;
      node.insertAfter($createParagraphNode());
    };
  }

  constructor(referenceType: PushEvaluatorProjectReferenceType, key?: NodeKey) {
    super(key);
    this.__referenceType = referenceType;
  }

  createDOM(_config: EditorConfig): HTMLElement {
    const element = document.createElement('div');
    element.className = styles.marker;
    return element;
  }

  updateDOM(): false {
    return false;
  }

  isInline(): false {
    return false;
  }

  getReferenceType(): PushEvaluatorProjectReferenceType {
    return this.getLatest().__referenceType;
  }

  getTextContent(): string {
    return evaluatorReferenceToken(this.getReferenceType());
  }

  exportJSON(): SerializedPushEvaluatorReferenceMarkerNode {
    return {
      ...super.exportJSON(),
      referenceType: this.getReferenceType(),
      type: 'push-evaluator-reference-marker',
      version: 1,
    };
  }

  decorate(): JSX.Element {
    return <ContextualReferenceAttachment referenceType={this.getReferenceType()} />;
  }
}

export const $createPushEvaluatorReferenceMarkerNode = (
  referenceType: PushEvaluatorProjectReferenceType,
): PushEvaluatorReferenceMarkerNode => $applyNodeReplacement(
  new PushEvaluatorReferenceMarkerNode(referenceType),
);

export const $isPushEvaluatorReferenceMarkerNode = (
  node: LexicalNode | null | undefined,
): node is PushEvaluatorReferenceMarkerNode => (
  node instanceof PushEvaluatorReferenceMarkerNode
);

const replaceInlineReferenceMarker = (
  textNode: Parameters<NonNullable<TextMatchTransformer['replace']>>[0],
  referenceType: PushEvaluatorProjectReferenceType,
): void => {
  const markerNode = $createPushEvaluatorReferenceMarkerNode(referenceType);
  const parentNode = textNode.getParent();
  if (!parentNode || !$isElementNode(parentNode)) {
    textNode.replace(markerNode);
    return;
  }

  let hasLeadingContent = textNode.getPreviousSibling() !== null;
  const trailingNodes: LexicalNode[] = [];
  let trailingNode = textNode.getNextSibling();
  while (trailingNode) {
    const nextTrailingNode = trailingNode.getNextSibling();
    trailingNodes.push(trailingNode);
    trailingNode = nextTrailingNode;
  }

  const trailingParagraph = $createParagraphNode();
  const leadingNode = textNode.getPreviousSibling();
  if ($isTextNode(leadingNode)) {
    leadingNode.setTextContent(leadingNode.getTextContent().trimEnd());
    if (leadingNode.getTextContentSize() === 0) {
      leadingNode.remove();
      hasLeadingContent = textNode.getPreviousSibling() !== null;
    }
  }
  const firstTrailingNode = trailingNodes[0];
  if ($isTextNode(firstTrailingNode)) {
    firstTrailingNode.setTextContent(
      firstTrailingNode.getTextContent().trimStart(),
    );
    if (firstTrailingNode.getTextContentSize() === 0) {
      firstTrailingNode.remove();
      trailingNodes.shift();
    }
  }
  if (trailingNodes.length > 0) {
    trailingParagraph.append(...trailingNodes);
  }
  textNode.remove();

  if (hasLeadingContent) {
    parentNode.insertAfter(markerNode);
  } else {
    parentNode.replace(markerNode);
  }
  if (!trailingParagraph.isEmpty()) {
    markerNode.insertAfter(trailingParagraph);
  }
};

export const PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER: TextMatchTransformer = {
  dependencies: [PushEvaluatorReferenceMarkerNode],
  export: (node) => $isPushEvaluatorReferenceMarkerNode(node)
    ? evaluatorReferenceToken(node.getReferenceType())
    : null,
  importRegExp: REFERENCE_MARKER_IMPORT_REGEXP,
  regExp: REFERENCE_MARKER_REGEXP,
  replace: (textNode, match) => {
    const referenceType = match[1] as PushEvaluatorProjectReferenceType;
    if (!PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES.includes(referenceType)) return;
    replaceInlineReferenceMarker(textNode, referenceType);
  },
  trigger: '}',
  type: 'text-match',
};

export type PushEvaluatorReferenceAttachmentProps = {
  projectId?: string;
  referenceType: PushEvaluatorProjectReferenceType;
  preview?: PushEvaluatorReferencePreview;
};

const ContextualReferenceAttachment = ({
  referenceType,
}: Pick<PushEvaluatorReferenceAttachmentProps, 'referenceType'>) => {
  const { projectId, previewByType } = useContext(
    PushEvaluatorReferenceAttachmentContext,
  );
  return (
    <PushEvaluatorReferenceAttachment
      projectId={projectId}
      referenceType={referenceType}
      preview={previewByType.get(referenceType)}
    />
  );
};

export const PushEvaluatorReferenceAttachment = ({
  projectId = '',
  referenceType,
  preview,
}: PushEvaluatorReferenceAttachmentProps) => {
  const displayName = preview?.displayName
    ?? REFERENCE_FALLBACK_NAMES[referenceType];
  const description = preview?.description
    ?? 'Опубликованная версия справочника недоступна.';
  const entries = preview?.entries ?? [];
  const tableBodyId = useId();
  const referenceKey = `${referenceType}:${preview?.version ?? 'unavailable'}:${entries.length}`;
  const [expandedReferenceKey, setExpandedReferenceKey] = useState<string | null>(
    null,
  );
  const [isExpanding, startExpansionTransition] = useTransition();
  const isExpanded = expandedReferenceKey === referenceKey;
  const visibleEntries = isExpanded
    ? entries
    : entries.slice(0, REFERENCE_PREVIEW_ROW_LIMIT);
  const hasHiddenEntries = entries.length > REFERENCE_PREVIEW_ROW_LIMIT;
  const hasReplacements = entries.some(entry => Boolean(entry.value?.trim()));
  const columnCount = hasReplacements ? 3 : 2;
  const href = evaluatorReferenceDictionaryHref(referenceType, projectId);
  const metadata = preview
    ? `Элемент редактора · ${displayName} · текущая v${preview.version} · ${formatEvaluatorReferenceEntryCount(entries.length)}`
    : `Элемент редактора · ${displayName} · версия не загружена`;
  const summaryText = isExpanded
    ? `Показаны все ${formatEvaluatorReferenceEntryCount(entries.length)}; свернуть`
    : `Показано ${visibleEntries.length} из ${entries.length} подходящих записей; таблица неполная`;

  const toggleAllEntries = () => {
    if (isExpanded) {
      setExpandedReferenceKey(null);
      return;
    }
    startExpansionTransition(() => {
      setExpandedReferenceKey(referenceKey);
    });
  };

  return (
    <section
      aria-label={`Справочник «${displayName}», только чтение`}
      className={styles.attachment}
      contentEditable={false}
      data-push-evaluator-reference-attachment="true"
      data-reference-type={referenceType}
      tabIndex={0}
    >
      <FloatingActionGroup
        aria-label={`Действия справочника «${displayName}»`}
        className={styles.buttonGroup}
        data-push-evaluator-reference-button-group="true"
        role="group"
      >
        <span className={styles.metadata} title={metadata}>
          {metadata}
        </span>
        <TableToolbarButton
          as="a"
          href={href}
          target="_blank"
          rel="noopener noreferrer"
          icon={<ExternalLink aria-hidden="true" size={16} />}
          tooltip="Открыть справочник в новой вкладке"
        />
      </FloatingActionGroup>

      <header className={styles.header}>
        <BookOpenText aria-hidden="true" className={styles.icon} size={18} />
        <h4 className={styles.title}>{displayName}</h4>
      </header>
      <p className={styles.description}>{description}</p>

      <div className={styles.tableViewport}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th scope="col">Значение</th>
              {hasReplacements && <th scope="col">Замена</th>}
              <th scope="col">Комментарий</th>
            </tr>
          </thead>
          <tbody id={tableBodyId}>
            {visibleEntries.length === 0 ? (
              <tr>
                <td className={styles.emptyCell} colSpan={columnCount}>
                  {preview ? 'Подходящих записей нет' : 'Справочник не подключён'}
                </td>
              </tr>
            ) : visibleEntries.map((entry, index) => (
              <tr key={`${entry.term}-${index}`}>
                <td>{entry.term || '—'}</td>
                {hasReplacements && <td>{entry.value?.trim() || '—'}</td>}
                <td>{entry.note?.trim() || '—'}</td>
              </tr>
            ))}
            {hasHiddenEntries && (
              <tr>
                <td className={styles.summaryCell} colSpan={columnCount}>
                  <PushButton
                    appearance="subtle"
                    aria-busy={isExpanding || undefined}
                    aria-controls={tableBodyId}
                    aria-expanded={isExpanded}
                    aria-label={isExpanded
                      ? `Свернуть справочник «${displayName}» до одной записи`
                      : `Показать все ${formatEvaluatorReferenceEntryCount(entries.length)} справочника «${displayName}»`}
                    className={styles.summaryAction}
                    disabled={isExpanding}
                    onClick={toggleAllEntries}
                    title={summaryText}
                    type="button"
                  >
                    {isExpanding ? 'Загрузка записей…' : summaryText}
                  </PushButton>
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
};
