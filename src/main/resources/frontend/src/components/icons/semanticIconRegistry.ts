import {
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  CircleCheck,
  CircleX,
  Copy,
  ExternalLink,
  Info,
  Menu,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Trash2,
  TriangleAlert,
  X,
  type LucideIcon,
} from 'lucide-react';

const iconDefinitions = {
  add: Plus,
  edit: Pencil,
  delete: Trash2,
  search: Search,
  close: X,
  refresh: RefreshCw,
  copy: Copy,
  open: ExternalLink,
  success: CircleCheck,
  warning: TriangleAlert,
  error: CircleX,
  info: Info,
  'chevron-left': ChevronLeft,
  'chevron-right': ChevronRight,
  'chevron-up': ChevronUp,
  'chevron-down': ChevronDown,
  menu: Menu,
} as const satisfies Record<string, LucideIcon>;

/** Canonical icon lookup. Consumers choose an intent, never a vendor symbol. */
export const semanticIconMap = Object.freeze(iconDefinitions);

export type SemanticIconName = keyof typeof iconDefinitions;

export const semanticIconNames = Object.freeze(
  Object.keys(iconDefinitions) as SemanticIconName[],
);
