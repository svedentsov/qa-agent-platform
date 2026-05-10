import type {
  DOMExportOutput,
  EditorConfig,
  LexicalNode,
  NodeKey,
  SerializedLexicalNode,
  Spread,
} from 'lexical';
import type { JSX } from 'react';

import {
  $applyNodeReplacement,
  $getNodeByKey,
  DecoratorNode,
} from 'lexical';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { MermaidDiagram } from '../../../../../components/shared/atoms';

export interface MermaidPayload {
  key?: NodeKey;
  source: string;
}

export type SerializedMermaidNode = Spread<
  {
    source: string;
    type: 'mermaid';
    version: 1;
  },
  SerializedLexicalNode
>;

export class MermaidNode extends DecoratorNode<JSX.Element> {
  __source: string;

  static getType(): string {
    return 'mermaid';
  }

  static clone(node: MermaidNode): MermaidNode {
    return new MermaidNode(node.__source, node.__key);
  }

  static importJSON(serializedNode: SerializedMermaidNode): MermaidNode {
    return $createMermaidNode({
      source: serializedNode.source,
    });
  }

  exportJSON(): SerializedMermaidNode {
    return {
      ...super.exportJSON(),
      source: this.getSource(),
      type: 'mermaid',
      version: 1,
    };
  }

  constructor(source: string, key?: NodeKey) {
    super(key);
    this.__source = source;
  }

  createDOM(_config: EditorConfig): HTMLElement {
    const div = document.createElement('div');
    div.className = 'editor-mermaid';
    return div;
  }

  updateDOM(): false {
    return false;
  }

  exportDOM(): DOMExportOutput {
    const preElement = document.createElement('pre');
    const codeElement = document.createElement('code');
    codeElement.className = 'language-mermaid';
    codeElement.textContent = this.getSource();
    preElement.append(codeElement);
    return { element: preElement };
  }

  getSource(): string {
    return this.getLatest().__source;
  }

  setSource(source: string): this {
    const writable = this.getWritable();
    writable.__source = source;
    return writable;
  }

  decorate(): JSX.Element {
    return (
      <MermaidNodeComponent
        nodeKey={this.getKey()}
        source={this.__source}
      />
    );
  }
}

function MermaidNodeComponent({
  nodeKey,
  source,
}: {
  nodeKey: NodeKey;
  source: string;
}): JSX.Element {
  const [editor] = useLexicalComposerContext();

  return (
    <MermaidDiagram
      chart={source}
      editable={editor.isEditable()}
      onChartChange={(nextSource) => {
        editor.update(() => {
          const node = $getNodeByKey(nodeKey);
          if ($isMermaidNode(node)) {
            node.setSource(nextSource);
          }
        });
      }}
    />
  );
}

export function $createMermaidNode({ source, key }: MermaidPayload): MermaidNode {
  return $applyNodeReplacement(new MermaidNode(source, key));
}

export function $isMermaidNode(
  node: LexicalNode | null | undefined,
): node is MermaidNode {
  return node instanceof MermaidNode;
}

export default MermaidNode;
