/**
 * Markdown трансформер для изображений
 * Поддерживает формат: ![alt text](url)
 */
import {
  TextMatchTransformer,
} from '@lexical/markdown';
import {
  $createTextNode,
  LexicalNode,
} from 'lexical';
import {
  $createImageNode,
  $isImageNode,
  ImageNode,
} from '../nodes/ImageNode';

export const IMAGE: TextMatchTransformer = {
  dependencies: [ImageNode],
  export: (node: LexicalNode) => {
    if (!$isImageNode(node)) {
      return null;
    }

    return `![${node.getAltText()}](${node.getSrc()})`;
  },
  importRegExp: /!(?:\[([^[]*)\])(?:\(([^(]+)\))/,
  regExp: /!(?:\[([^[]*)\])(?:\(([^(]+)\))$/,
  replace: (textNode, match) => {
    const [, altText, src] = match;
    const imageNode = $createImageNode({
      altText: altText || '',
      maxWidth: 800,
      src,
    });
    textNode.replace(imageNode);
  },
  trigger: ')',
  type: 'text-match',
};

export default IMAGE;