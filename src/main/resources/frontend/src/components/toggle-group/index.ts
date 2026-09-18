/**
 * ToggleGroup Components - Atomic Design
 * 
 * Иерархия компонентов:
 * - Atoms: базовые строительные блоки (ToggleButton, ToggleHighlight)
 * - Molecules: комбинации атомов (ToggleGroup)
 * - Organisms: сложные специализированные компоненты (NavigationTabs, ToggleGroupNav)
 * 
 * @example
 * // Использование молекулы
 * import { ToggleGroup } from '../components/toggle-group';
 * 
 * // Использование организма
 * import { NavigationTabs } from '../components/toggle-group';
 * 
 * // Использование атомов
 * import { ToggleButton } from '../components/toggle-group';
 */

// Atoms
export { ToggleButton, ToggleHighlight } from './atoms';
export type { ToggleButtonProps, ToggleHighlightProps } from './atoms';

// Molecules
export { ToggleGroup } from './molecules';
export type { ToggleGroupProps, ToggleOption } from './molecules';

// Organisms
export { NavigationTabs, SectionNavigation, ToggleGroupNav } from './organisms';
export type {
  NavigationTabsProps,
  SectionNavigationProps,
  ToggleGroupNavProps,
} from './organisms';

// Для обратной совместимости - реэкспорт ToggleOption как ToggleGroupOption
export type { ToggleOption as ToggleGroupOption } from './molecules';
