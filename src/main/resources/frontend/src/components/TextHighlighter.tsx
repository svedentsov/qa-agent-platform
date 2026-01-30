import React, { useMemo, Children, isValidElement, ReactNode } from 'react';

const escapeRegex = (text: string): string => {
  return text.replace(/[-[\]{}()*+?.,\\^$|#\s]/g, '\\$&');
};

interface TextHighlighterProps {
  children: ReactNode;
  highlight: string;
}

export const TextHighlighter: React.FC<TextHighlighterProps> = ({ children, highlight }) => {
  const { splitRegex, matchRegex } = useMemo(() => {
    const trimmed = highlight.trim();
    if (!trimmed) {
      return { splitRegex: null, matchRegex: null };
    }
    const words = trimmed.split(/\s+/).filter(w => w.length > 0);
    const searchTerms = new Set<string>();
    if (words.length > 1) {
        searchTerms.add(trimmed);
    }
    words.forEach(w => searchTerms.add(w));
    const sortedTerms = Array.from(searchTerms).sort((a, b) => b.length - a.length);
    if (sortedTerms.length === 0) {
        return { splitRegex: null, matchRegex: null };
    }
    const patternString = sortedTerms.map(escapeRegex).join('|');
    const splitRegex = new RegExp(`(${patternString})`, 'gi');
    const matchRegex = new RegExp(`^(${patternString})$`, 'i');
    return { splitRegex, matchRegex };
  }, [highlight]);

  const highlightChildren = (node: ReactNode): ReactNode => {
    if (!splitRegex || !matchRegex) {
      return node;
    }
    return Children.map(node, (child) => {
      if (typeof child === 'string') {
        return child.split(splitRegex).map((part, index) => {
            if (matchRegex.test(part)) {
                return <mark key={index}>{part}</mark>;
            }
            return part;
        });
      }
      if (isValidElement(child) && child.props.children) {
        return React.cloneElement(child, {
          ...child.props,
          children: highlightChildren(child.props.children),
        });
      }
      return child;
    });
  };

  return <>{highlightChildren(children)}</>;
};
