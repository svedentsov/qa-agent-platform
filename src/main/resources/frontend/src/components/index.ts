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
export type { DialogBeforeClose, DialogDismissReason } from '../hooks/useDialogDismissGuard';
// Details drawer organism and its action-bar molecule (Atomic Design)
export {
  DetailsDrawer,
  DetailsDrawerActionBar,
  DetailsDrawerPeekHeader,
} from './details-drawer';
export type {
  DetailsDrawerActionAlignment,
  DetailsDrawerActionBarProps,
  DetailsDrawerModalType,
  DetailsDrawerPosition,
  DetailsDrawerProps,
  DetailsDrawerSize,
  DetailsDrawerVariant,
  DetailsDrawerPeekHeaderMetadata,
  DetailsDrawerPeekHeaderMetadataItem,
  DetailsDrawerPeekHeaderProps,
} from './details-drawer';
export { DateField, isIsoDate } from './DateField';
export type { DateFieldProps, IsoDate } from './DateField';
export { Field, Fieldset, FormField, FormFieldsGrid } from './FormFields';
export type { FieldProps, FieldsetProps, FormFieldsGridProps } from './FormFields';
export { ModalOverlay } from './ModalOverlay';
export type { ModalOverlayProps } from './ModalOverlay';
export { Popover } from './Popover';
export type { PopoverProps } from './Popover';
export { Tooltip } from './Tooltip';
export type { TooltipProps } from './Tooltip';
export { FeedbackBanner, PageState } from './feedback';
export type {
  FeedbackBannerProps,
  FeedbackBannerTone,
  PageStateAction,
  PageStateKind,
  PageStateProps,
  PageStateVariant,
} from './feedback';
export { notify, platformToast, usePlatformToast } from './toast';
export type { PlatformToastIntent, PlatformToastOptions } from './toast';

// Inputs
export { SearchInput } from './SearchInput';
export type { SearchInputProps, SearchInputSize } from './SearchInput';

// Option menu (Atomic Design)
export {
  OptionMenuItem,
  OptionMenuPanel,
  OptionMenuStatePill,
} from './option-menu';
export type {
  OptionMenuCountTone,
  OptionMenuItemProps,
  OptionMenuItemRole,
  OptionMenuOption,
  OptionMenuPanelProps,
  OptionMenuStatePillProps,
} from './option-menu';

// Choice and range controls
export { RadioGroup, Slider, Switch } from './controls';
export type {
  RadioGroupProps,
  RadioOption,
  SliderProps,
  SwitchProps,
} from './controls';

// Semantic icon policy
export {
  AppIcon,
  APP_ICON_DEFAULT_SIZE,
  APP_ICON_SIZES,
  APP_ICON_STROKE_WIDTH,
  semanticIconMap,
  semanticIconNames,
} from './icons';
export type {
  AppIconProps,
  AppIconSize,
  SemanticIconName,
} from './icons';

// Tabs
export { Tabs } from './Tabs';
export type { TabsProps, Tab } from './Tabs';

// ToggleGroup (Atomic Design)
export { 
    ToggleGroup, 
    ToggleButton, 
    ToggleHighlight,
    NavigationTabs,
    SectionNavigation,
    ToggleGroupNav,
} from './toggle-group';
export type { 
    ToggleGroupProps, 
    ToggleOption,
    ToggleGroupOption,
    ToggleButtonProps,
    ToggleHighlightProps,
    NavigationTabsProps,
    SectionNavigationProps,
    ToggleGroupNavProps,
} from './toggle-group';
