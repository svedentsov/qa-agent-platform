// Глобальные UI компоненты

// Элементы - базовые строительные блоки
export {
  Heading, 
  Button, 
  Input, 
  Select, 
  Textarea, 
  Checkbox,
  Badge
} from './elements';
export type { 
  HeadingLevel, HeadingVariant, HeadingSize, HeadingProps,
  ButtonVariant, ButtonSize, ButtonProps,
  InputSize, InputProps,
  SelectSize, SelectOption, SelectProps,
  TextareaSize, TextareaProps,
  CheckboxProps,
  BadgeVariant, BadgeSize, BadgeProps
} from './elements';

// FilterSidebar (Atomic Design)
export { FilterSidebar } from './filter-sidebar';
export type { FilterSidebarItem, FilterSidebarProps } from './filter-sidebar';

// ProjectSidebar (Atomic Design)
export { ProjectSidebar } from './project-sidebar';
export type {
  ProjectSidebarItem,
  ProjectSidebarMetric,
  ProjectSidebarFilter,
  ProjectSidebarItemIntentHandler,
  ProjectSidebarProps,
  ProjectSidebarReorderHandler,
  ProjectSidebarSelectHandler,
  ProjectSidebarVariant,
} from './project-sidebar';

// Table of contents (Atomic Design)
export { TableOfContents } from './table-of-contents';
export type {
  TableOfContentsProps,
  TableOfContentsItem,
  TableOfContentsItemSelectHandler,
} from './table-of-contents';

// Navigation list (Atomic Design)
export { NavigationList, NavigationListItem, NavigationItemRenameForm } from './navigation-list';
export type {
  NavigationListEntry,
  NavigationListProps,
  NavigationListItemProps,
  NavigationItemRenameFormProps,
} from './navigation-list';

// Контейнеры - составные компоненты из элементов
export {
  SectionHeader,
  FormGroup,
  CollapsibleSection,
  AppHeader,
  SidebarLayoutShell,
  SidebarToggleButton,
} from './containers';
export type { 
  SectionHeaderSpacing, SectionHeaderVariant, SectionHeaderAlign, SectionHeaderProps,
  FormGroupProps,
  CollapsibleSectionProps,
  AppHeaderProps,
  SidebarLayoutShellProps,
  SidebarToggleButtonProps
} from './containers';

// Модальные окна
export { Modal } from './Modal';
export type { ModalProps } from './Modal';
export { FormField, FormFieldsGrid } from './FormFields';
export { ModalOverlay } from './ModalOverlay';

// Inputs
export { SearchInput } from './SearchInput';
export type { SearchInputProps, SearchInputSize } from './SearchInput';

// Tabs
export { Tabs } from './Tabs';
export type { TabsProps, Tab } from './Tabs';

// ToggleGroup (Atomic Design)
export { 
    ToggleGroup, 
    ToggleButton, 
    ToggleHighlight,
    NavigationTabs 
} from './toggle-group';
export type { 
    ToggleGroupProps, 
    ToggleOption,
    ToggleGroupOption,
    ToggleButtonProps,
    ToggleHighlightProps,
    NavigationTabsProps
} from './toggle-group';
