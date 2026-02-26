// Элементы - базовые строительные блоки (глобальные)
export { Heading, Button } from '../../../../components/elements';
export type { 
  HeadingLevel, HeadingVariant, HeadingSize, HeadingProps,
  ButtonVariant, ButtonSize, ButtonProps
} from '../../../../components/elements';

// Контейнеры - составные компоненты из элементов (глобальные)
export { SectionHeader } from '../../../../components/containers';
export type { SectionHeaderSpacing, SectionHeaderVariant, SectionHeaderAlign, SectionHeaderProps } from '../../../../components/containers';

// Компоненты для редактирования шагов
export { StepsEditor } from './StepsEditor';
export { StepNavigation } from './StepNavigation';

// UI компоненты
export { PageHeader } from './PageHeader';
export type { PageHeaderProps, PageHeaderAction, HeaderTab } from './PageHeader';

// Состояния
export { LoadingState } from './LoadingState';
export { ErrorState } from './ErrorState';
export { TestCaseSkeleton } from './TestCaseSkeleton';
export { TestingPageSkeleton } from './TestingPageSkeleton';

// Информационные компоненты
export { InfoCard } from './InfoCard';
export { InfoRow } from './InfoRow';

// AI компоненты
export { AIReviewPanel } from '../AIReviewPanel';
export { SimilarTestCasesModal } from '../SimilarTestCasesModal';
