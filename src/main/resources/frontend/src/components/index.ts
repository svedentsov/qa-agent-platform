// Глобальные UI компоненты
// Элементы - базовые строительные блоки
export { Heading, Button } from './elements';
export type { 
  HeadingLevel, HeadingVariant, HeadingSize, HeadingProps,
  ButtonVariant, ButtonSize, ButtonProps
} from './elements';

// Контейнеры - составные компоненты из элементов
export { SectionHeader } from './containers';
export type { 
  SectionHeaderSpacing, SectionHeaderVariant, SectionHeaderAlign, SectionHeaderProps 
} from './containers';

// Модальные окна
export { Modal } from './Modal';
export { ModalOverlay } from './ModalOverlay';

// Inputs
export { SearchInput } from './SearchInput';
export type { SearchInputProps, SearchInputSize } from './SearchInput';

// Tabs
export { Tabs } from './Tabs';
export type { TabsProps, Tab } from './Tabs';
