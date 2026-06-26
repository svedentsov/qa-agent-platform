import type { ReactNode } from 'react';
import type { ContextMenuItem } from '../menu';

export interface NavigationListEntry {
  id: string;
  title: string;
  description?: ReactNode;
  timestamp?: string;
  href?: string;
  searchText?: string;
  indentLevel?: number;
  leadingControl?: ReactNode;
  leadingIcon?: ReactNode;
  badge?: ReactNode;
  trailing?: ReactNode;
  details?: ReactNode;
  actions?: ContextMenuItem[];
  isMuted?: boolean;
}
