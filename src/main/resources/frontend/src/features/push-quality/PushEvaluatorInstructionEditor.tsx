import { BookOpenText } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  $createRangeSelection,
  $createParagraphNode,
  $getRoot,
  $getSelection,
  $getNearestNodeFromDOMNode,
  $isRangeSelection,
  $isTextNode,
  $setSelection,
  type LexicalEditor,
  type RangeSelection,
} from 'lexical';
import { $insertNodeToNearestRoot } from '@lexical/utils';

import { KnowledgeEditor } from '../knowledge/components/editor';
import { DropdownMenu } from '../../components/menu';
import {
  listPushProjectDictionaries,
  type PushProjectDictionaryState,
} from './pushProfileApi';
import {
  PushFeedbackBanner,
  PushText,
} from './PushQualityPlatformUi';
import {
  insertEvaluatorReference,
  parseEvaluatorInstructionReferences,
  PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES,
  type PushEvaluatorReferencePreview,
  type PushEvaluatorProjectReferenceType,
} from './pushEvaluatorInstructionAuthoring';
import {
  $createPushEvaluatorReferenceMarkerNode,
  PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
  PushEvaluatorReferenceAttachmentProvider,
  PushEvaluatorReferenceMarkerNode,
} from './PushEvaluatorReferenceAttachment';
import styles from './PushEvaluatorInstructionEditor.module.css';

const REFERENCE_EDITOR_NODES = [PushEvaluatorReferenceMarkerNode];
const REFERENCE_MARKDOWN_TRANSFORMERS = [
  PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
];

type ScrollPosition = {
  element: HTMLElement;
  left: number;
  top: number;
};

const captureScrollableAncestors = (
  root: HTMLElement | null,
): ScrollPosition[] => {
  const positions: ScrollPosition[] = [];
  let current = root?.parentElement ?? null;

  while (current) {
    const isDrawerBody = current.matches('[data-details-drawer-body="true"]');
    const canScroll = current.scrollHeight > current.clientHeight
      || current.scrollWidth > current.clientWidth;
    if (isDrawerBody || canScroll) {
      positions.push({
        element: current,
        left: current.scrollLeft,
        top: current.scrollTop,
      });
    }
    current = current.parentElement;
  }

  return positions;
};

const restoreScrollPositions = (positions: readonly ScrollPosition[]): void => {
  positions.forEach(({ element, left, top }) => {
    element.scrollLeft = left;
    element.scrollTop = top;
  });
};

export type PushEvaluatorInstructionEditorProps = {
  value: string;
  readOnly?: boolean;
  onChange: (value: string) => void;
};

export const PushEvaluatorInstructionEditor: React.FC<
  PushEvaluatorInstructionEditorProps
> = ({ value, readOnly = false, onChange }) => {
  const rootRef = useRef<HTMLElement>(null);
  const pendingSelectionRef = useRef<{
    start: number;
    end: number;
    scrollPositions: ScrollPosition[];
  } | null>(null);
  const lexicalEditorRef = useRef<LexicalEditor | null>(null);
  const visualSelectionRef = useRef<RangeSelection | null>(null);
  const removeSelectionListenerRef = useRef<(() => void) | null>(null);
  const [markdown, setMarkdown] = useState(value);
  const [editorRevision, setEditorRevision] = useState(0);
  const [dictionaryStates, setDictionaryStates] = useState<
    PushProjectDictionaryState[]
  >([]);
  const [dictionaryPreviewError, setDictionaryPreviewError] = useState('');
  const lastExternalValue = useRef(value);
  const pendingLocalValues = useRef(new Set<string>());
  const projectId = typeof window === 'undefined'
    ? ''
    : new URLSearchParams(window.location.search).get('projectId') ?? '';

  useEffect(() => {
    if (pendingLocalValues.current.has(value)) {
      pendingLocalValues.current.clear();
      lastExternalValue.current = value;
      return;
    }
    if (value === lastExternalValue.current) return;
    pendingLocalValues.current.clear();
    lastExternalValue.current = value;
    if (value === markdown) return;
    setMarkdown(value);
    setEditorRevision(current => current + 1);
  }, [markdown, value]);

  const references = useMemo(
    () => parseEvaluatorInstructionReferences(markdown),
    [markdown],
  );

  useEffect(() => {
    if (!projectId) {
      setDictionaryStates([]);
      setDictionaryPreviewError('');
      return undefined;
    }

    let active = true;
    setDictionaryPreviewError('');
    void listPushProjectDictionaries(projectId).then((states) => {
      if (!active) return;
      setDictionaryStates(states);
    }).catch((error: unknown) => {
      if (!active) return;
      setDictionaryStates([]);
      setDictionaryPreviewError(
        error instanceof Error && error.message
          ? error.message
          : 'Не удалось загрузить справочники проекта.',
      );
    });

    return () => {
      active = false;
    };
  }, [projectId]);

  const referencePreviews = useMemo<PushEvaluatorReferencePreview[]>(
    () => dictionaryStates.flatMap((state) => {
      const published = state.latestPublished;
      if (!published || !references.referenceTypes.includes(state.type)) return [];
      return [{
        type: state.type,
        displayName: published.displayName,
        description: published.description,
        version: published.version,
        entries: published.entries,
      }];
    }),
    [dictionaryStates, references.referenceTypes],
  );

  const referencePreviewByType = useMemo(
    () => new Map(referencePreviews.map(preview => [preview.type, preview])),
    [referencePreviews],
  );

  const updateMarkdown = useCallback((next: string) => {
    pendingLocalValues.current.add(next);
    setMarkdown(current => current === next ? current : next);
    onChange(next);
  }, [onChange]);

  const handleEditorReady = useCallback((editor: LexicalEditor | null) => {
    removeSelectionListenerRef.current?.();
    removeSelectionListenerRef.current = null;
    lexicalEditorRef.current = editor;
    visualSelectionRef.current = null;
    if (!editor) return;

    const captureSelection = (editorState = editor.getEditorState()) => {
      editorState.read(() => {
        const selection = $getSelection();
        visualSelectionRef.current = $isRangeSelection(selection)
          ? selection.clone()
          : null;
      });
    };
    captureSelection();
    removeSelectionListenerRef.current = editor.registerUpdateListener(({
      editorState,
    }) => captureSelection(editorState));
  }, []);

  useEffect(() => () => {
    removeSelectionListenerRef.current?.();
  }, []);

  const rememberVisualSelection = useCallback(() => {
    const editor = lexicalEditorRef.current;
    const rootElement = editor?.getRootElement();
    const domSelection = window.getSelection();
    const anchorDomNode = domSelection?.anchorNode;
    const focusDomNode = domSelection?.focusNode;
    if (
      !editor
      || !rootElement
      || !anchorDomNode
      || !focusDomNode
      || !rootElement.contains(anchorDomNode)
      || !rootElement.contains(focusDomNode)
    ) return;

    editor.update(() => {
      const anchorNode = $getNearestNodeFromDOMNode(anchorDomNode);
      const focusNode = $getNearestNodeFromDOMNode(focusDomNode);
      if (!$isTextNode(anchorNode) || !$isTextNode(focusNode)) return;

      const selection = $createRangeSelection();
      selection.anchor.set(
        anchorNode.getKey(),
        Math.min(domSelection.anchorOffset, anchorNode.getTextContentSize()),
        'text',
      );
      selection.focus.set(
        focusNode.getKey(),
        Math.min(domSelection.focusOffset, focusNode.getTextContentSize()),
        'text',
      );
      visualSelectionRef.current = selection;
    }, { discrete: true });
  }, []);

  const releaseVisualSelection = useCallback((
    event: React.FocusEvent<HTMLElement>,
  ) => {
    const nextTarget = event.relatedTarget;
    if (
      !(nextTarget instanceof HTMLElement)
      || event.currentTarget.contains(nextTarget)
      || !nextTarget.matches('input, textarea, select, [contenteditable="true"]')
    ) return;

    visualSelectionRef.current = null;
    lexicalEditorRef.current?.update(() => {
      $setSelection(null);
    }, { discrete: true, tag: 'skip-scroll-into-view' });
  }, []);

  const restoreVisualFocusAndScroll = useCallback((
    scrollPositions: readonly ScrollPosition[],
  ) => {
    let secondFrameId: number | undefined;
    const frameId = window.requestAnimationFrame(() => {
      lexicalEditorRef.current?.getRootElement()?.focus({ preventScroll: true });
      restoreScrollPositions(scrollPositions);
      secondFrameId = window.requestAnimationFrame(() => {
        restoreScrollPositions(scrollPositions);
      });
    });
    return () => {
      window.cancelAnimationFrame(frameId);
      if (secondFrameId !== undefined) {
        window.cancelAnimationFrame(secondFrameId);
      }
    };
  }, []);

  const insertVisualReference = useCallback((
    referenceType: PushEvaluatorProjectReferenceType,
  ) => {
    const editor = lexicalEditorRef.current;
    if (!editor) return;
    const savedSelection = visualSelectionRef.current?.clone() ?? null;
    const scrollPositions = captureScrollableAncestors(rootRef.current);

    editor.update(() => {
      if (savedSelection) {
        $setSelection(savedSelection);
      }
      const currentSelection = $getSelection();
      const rangeSelection = $isRangeSelection(currentSelection)
        ? currentSelection
        : $getRoot().selectEnd();
      if (!rangeSelection.isCollapsed()) {
        rangeSelection.removeText();
      }

      const referenceNode = $createPushEvaluatorReferenceMarkerNode(
        referenceType,
      );
      const insertedReference = $insertNodeToNearestRoot(referenceNode);
      const nextNode = insertedReference.getNextSibling();
      if (nextNode) {
        nextNode.selectStart();
      } else {
        const trailingParagraph = $createParagraphNode();
        insertedReference.insertAfter(trailingParagraph);
        trailingParagraph.selectStart();
      }
    }, { discrete: true });

    visualSelectionRef.current = null;
    restoreVisualFocusAndScroll(scrollPositions);
  }, [restoreVisualFocusAndScroll]);

  const addReference = useCallback((
    referenceType: PushEvaluatorProjectReferenceType,
  ) => {
    const textarea = rootRef.current?.querySelector<HTMLTextAreaElement>(
      'textarea',
    );
    if (!textarea) {
      insertVisualReference(referenceType);
      return;
    }

    const insertion = insertEvaluatorReference(
      markdown,
      referenceType,
      textarea.selectionStart,
      textarea.selectionEnd,
    );
    pendingSelectionRef.current = {
      start: insertion.selectionStart,
      end: insertion.selectionEnd,
      scrollPositions: captureScrollableAncestors(rootRef.current),
    };
    updateMarkdown(insertion.markdown);
  }, [insertVisualReference, markdown]);

  useLayoutEffect(() => {
    const pending = pendingSelectionRef.current;
    if (!pending) return undefined;

    let restoreFrameId: number | undefined;
    const frameId = window.requestAnimationFrame(() => {
      const textarea = rootRef.current?.querySelector<HTMLTextAreaElement>(
        'textarea',
      );
      if (!textarea) return;
      textarea.focus({ preventScroll: true });
      textarea.setSelectionRange(pending.start, pending.end);
      restoreScrollPositions(pending.scrollPositions);
      restoreFrameId = window.requestAnimationFrame(() => {
        restoreScrollPositions(pending.scrollPositions);
      });
      pendingSelectionRef.current = null;
    });

    return () => {
      window.cancelAnimationFrame(frameId);
      if (restoreFrameId !== undefined) {
        window.cancelAnimationFrame(restoreFrameId);
      }
    };
  }, [editorRevision, markdown]);

  return (
    <section
      ref={rootRef}
      className={styles.root}
      aria-labelledby="push-evaluator-instruction-heading"
      data-push-evaluator-instruction-editor="true"
      onBlurCapture={releaseVisualSelection}
    >
      <div className={styles.heading}>
        <PushText
          id="push-evaluator-instruction-heading"
          as="h3"
          size={500}
          weight="semibold"
        >
          Инструкция
        </PushText>
      </div>

      {references.unknownTypes.length > 0 && (
        <PushFeedbackBanner intent="error" title="Неизвестная ссылка на справочник">
          Исправьте маркеры: {references.unknownTypes.join(', ')}.
        </PushFeedbackBanner>
      )}

      {dictionaryPreviewError && (
        <PushFeedbackBanner intent="error" title="Не удалось показать справочник">
          {dictionaryPreviewError}
        </PushFeedbackBanner>
      )}

      <PushEvaluatorReferenceAttachmentProvider
        projectId={projectId}
        previewByType={referencePreviewByType}
      >
        <KnowledgeEditor
          // KnowledgeEditor swaps its composer for a viewer while read-only.
          // Remount with the current Markdown when a save unlocks local editing.
          key={`${editorRevision}:${readOnly ? 'read' : 'edit'}`}
          initialContent={markdown}
          autoFocus={false}
          onChange={updateMarkdown}
          onEditorReady={handleEditorReady}
          editable={!readOnly}
          showPageTitle={false}
          showTableOfContents={false}
          className={styles.editor}
          additionalNodes={REFERENCE_EDITOR_NODES}
          additionalMarkdownTransformers={REFERENCE_MARKDOWN_TRANSFORMERS}
          toolbarDensity="compact"
          toolbarActions={(
            <div
              className={styles.referenceMenuCapture}
              onMouseDownCapture={rememberVisualSelection}
              onKeyDownCapture={(event) => {
                if (['Enter', ' ', 'ArrowDown'].includes(event.key)) {
                  rememberVisualSelection();
                }
              }}
            >
              <DropdownMenu
                className={styles.referenceMenu}
                triggerIcon={<BookOpenText aria-hidden="true" size={16} />}
                triggerAriaLabel="Вставить ссылку на справочник"
                triggerSize="lg"
                disabled={readOnly}
                minWidth={260}
                items={PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES.map(type => ({
                  key: type,
                  label: dictionaryStates.find(state => state.type === type)
                    ?.latestPublished?.displayName
                    ?? dictionaryStates.find(state => state.type === type)
                      ?.draft?.displayName
                    ?? type,
                  onClick: () => addReference(type),
                }))}
              />
            </div>
          )}
          tableClassName="data-table-document"
          enableTableCellResizing={false}
          heightMode="content"
          stickyToolbar
        />
      </PushEvaluatorReferenceAttachmentProvider>
    </section>
  );
};
