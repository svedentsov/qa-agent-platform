import type { ReactNode } from 'react';
import type { PageHeaderAction } from '../components/shared';

export interface TestCaseHeaderActionIcons {
  close?: ReactNode;
  review?: ReactNode;
  save?: ReactNode;
}

export interface TestCaseHeaderActionsOptions {
  isCreateMode: boolean;
  isLoading: boolean;
  isDirty: boolean;
  isReviewing: boolean;
  onClose: () => void;
  onSave: () => void;
  onReview: () => void;
  icons?: TestCaseHeaderActionIcons;
}

export const buildTestCaseHeaderActions = ({
  isCreateMode,
  isLoading,
  isDirty,
  isReviewing,
  onClose,
  onSave,
  onReview,
  icons = {},
}: TestCaseHeaderActionsOptions): PageHeaderAction[] => {
  const actions: PageHeaderAction[] = [
    {
      label: 'Закрыть',
      icon: icons.close,
      variant: 'secondary',
      onClick: onClose,
      mobileIconOnly: true,
    },
  ];

  if (!isCreateMode) {
    actions.push({
      label: 'Ревью',
      icon: icons.review,
      variant: 'secondary',
      onClick: onReview,
      disabled: isLoading || isReviewing || isDirty,
      title: isDirty
        ? 'Сохраните изменения перед ревью'
        : 'Открыть ревью сохранённого тест-кейса',
      mobileIconOnly: true,
    });
  }

  actions.push({
    label: isCreateMode ? 'Создать' : 'Сохранить',
    icon: isLoading ? undefined : icons.save,
    variant: 'primary',
    onClick: onSave,
    loading: isLoading,
    mobileIconOnly: true,
  });

  return actions;
};
