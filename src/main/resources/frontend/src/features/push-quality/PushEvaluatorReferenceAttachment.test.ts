import {
  $convertFromMarkdownString,
  $convertToMarkdownString,
} from '@lexical/markdown';
import {
  $createTextNode,
  $getRoot,
  $isParagraphNode,
  createEditor,
} from 'lexical';
import { describe, expect, it } from 'vitest';

import { MARKDOWN_TRANSFORMERS } from '../knowledge/components/editor';
import {
  PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
  PushEvaluatorReferenceMarkerNode,
} from './PushEvaluatorReferenceAttachment';

describe('PushEvaluatorReferenceMarkerNode', () => {
  it('keeps an editable paragraph after a terminal reference attachment', () => {
    const source = '{{reference:EDITORIAL_LEXICON}}';
    const transformers = [
      PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
      ...MARKDOWN_TRANSFORMERS,
    ];
    const editor = createEditor({
      namespace: 'PushEvaluatorTerminalReferenceMarkerNodeTest',
      nodes: [PushEvaluatorReferenceMarkerNode],
      onError: error => { throw error; },
    });
    let rootChildTypes: string[] = [];
    let exported = '';

    editor.update(() => {
      $convertFromMarkdownString(source, transformers);
    }, { discrete: true });
    editor.getEditorState().read(() => {
      rootChildTypes = $getRoot().getChildren().map(node => node.getType());
      exported = $convertToMarkdownString(transformers);
    });

    expect(rootChildTypes).toEqual([
      'push-evaluator-reference-marker',
      'paragraph',
    ]);
    expect(exported.trimEnd()).toBe(source);
  });

  it('keeps an editable paragraph between adjacent reference attachments', () => {
    const source = [
      '{{reference:EDITORIAL_LEXICON}}',
      '',
      '{{reference:EXCEPTIONS}}',
    ].join('\n');
    const transformers = [
      PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
      ...MARKDOWN_TRANSFORMERS,
    ];
    const editor = createEditor({
      namespace: 'PushEvaluatorAdjacentReferenceMarkerNodeTest',
      nodes: [PushEvaluatorReferenceMarkerNode],
      onError: error => { throw error; },
    });
    let rootChildTypes: string[] = [];
    let exported = '';

    editor.update(() => {
      $convertFromMarkdownString(source, transformers);
    }, { discrete: true });
    editor.update(() => {
      const betweenReferences = $getRoot().getChildAtIndex(1);
      if (!$isParagraphNode(betweenReferences)) {
        throw new Error('Expected an editable paragraph between references');
      }
      betweenReferences.append($createTextNode('Текст между справочниками'));
    }, { discrete: true });
    editor.getEditorState().read(() => {
      rootChildTypes = $getRoot().getChildren().map(node => node.getType());
      exported = $convertToMarkdownString(transformers);
    });

    expect(rootChildTypes).toEqual([
      'push-evaluator-reference-marker',
      'paragraph',
      'push-evaluator-reference-marker',
      'paragraph',
    ]);
    expect(exported).toContain([
      '{{reference:EDITORIAL_LEXICON}}',
      '',
      'Текст между справочниками',
      '',
      '{{reference:EXCEPTIONS}}',
    ].join('\n'));
  });

  it('normalizes an inline marker into an atomic block at the authored position', () => {
    const source = 'До {{reference:EDITORIAL_LEXICON}} после.';
    const transformers = [
      PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
      ...MARKDOWN_TRANSFORMERS,
    ];
    const editor = createEditor({
      namespace: 'PushEvaluatorReferenceMarkerNodeTest',
      nodes: [PushEvaluatorReferenceMarkerNode],
      onError: error => { throw error; },
    });
    let exported = '';

    editor.update(() => {
      $convertFromMarkdownString(source, transformers);
      exported = $convertToMarkdownString(transformers);
    }, { discrete: true });

    expect(exported).toBe([
      'До',
      '',
      '{{reference:EDITORIAL_LEXICON}}',
      '',
      'после.',
    ].join('\n'));
  });
});
