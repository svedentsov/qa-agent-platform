import React, {
  createContext,
  useContext,
  useMemo,
} from 'react';
import type { ContextMenuItem } from '../menu';

const DataTableContextMenuActionsContext = createContext<
  readonly ContextMenuItem[]
>([]);

type Props = {
  actions: readonly ContextMenuItem[];
  children: React.ReactNode;
};

/**
 * Adds page-scoped commands to every DataTable row without coupling the
 * reusable table package to a product feature.
 */
export const DataTableContextMenuActionsProvider: React.FC<Props> = ({
  actions,
  children,
}) => {
  const value = useMemo(() => [...actions], [actions]);
  return (
    <DataTableContextMenuActionsContext.Provider value={value}>
      {children}
    </DataTableContextMenuActionsContext.Provider>
  );
};

export const useDataTableContextMenuActions = (): readonly ContextMenuItem[] => (
  useContext(DataTableContextMenuActionsContext)
);
