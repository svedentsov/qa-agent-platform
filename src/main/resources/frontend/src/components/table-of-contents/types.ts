import React from 'react';

export interface TableOfContentsItem {
  id: string;
  level?: number;
  title: string;
  href?: string;
}

export interface TableOfContentsIndicatorStyle {
  height: number;
  top: number;
}

export type TableOfContentsItemSelectHandler = (
  event: React.MouseEvent<HTMLAnchorElement>,
  item: TableOfContentsItem,
) => void;
