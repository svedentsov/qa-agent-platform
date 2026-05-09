import React, { ElementType, HTMLAttributes, ReactNode } from 'react';
import './MarkdownSurface.css';

export const MARKDOWN_SURFACE_CLASS = 'markdown-surface';

export function getMarkdownSurfaceClassName(className?: string): string {
  return [MARKDOWN_SURFACE_CLASS, className].filter(Boolean).join(' ');
}

interface MarkdownSurfaceProps extends HTMLAttributes<HTMLElement> {
  as?: ElementType;
  children: ReactNode;
}

export function MarkdownSurface({
  as: Component = 'div',
  className,
  children,
  ...props
}: MarkdownSurfaceProps) {
  return (
    <Component className={getMarkdownSurfaceClassName(className)} {...props}>
      {children}
    </Component>
  );
}
