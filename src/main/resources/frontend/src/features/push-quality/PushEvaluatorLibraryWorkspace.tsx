import React from 'react';
import { Plus } from 'lucide-react';
import { PushButton } from './PushQualityPlatformUi';
import { PushEvaluatorCatalogTable } from './PushEvaluatorCatalogTable';
import { PushEvaluatorCreatePanel } from './PushEvaluatorCreatePanel';
import { PushEvaluatorDetailsDrawer } from './PushEvaluatorDetailsDrawer';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { usePushEvaluatorCatalog } from './usePushEvaluatorCatalog';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

export const PushEvaluatorLibraryWorkspace: React.FC<{
  canManageGlobalCatalog?: boolean;
}> = ({ canManageGlobalCatalog = false }) => {
  const catalog = usePushEvaluatorCatalog({ canManageGlobalCatalog });

  return (
    <PushQualitySectionShell
      activeSection="evaluators"
      layout="detail-first"
      projectId={catalog.projectId}
      onProjectChange={catalog.changeProject}
      actions={canManageGlobalCatalog ? (
        <PushButton
          appearance="primary"
          icon={<Plus />}
          onClick={catalog.toggleCreatePanel}
        >
          Новая проверка
        </PushButton>
      ) : undefined}
    >
      <div className={styles.workspace}>
        <PushEvaluatorCreatePanel
          open={catalog.showCreate}
          draft={catalog.createDraft}
          error={catalog.createError}
          busy={catalog.createBusy}
          onDraftChange={catalog.updateCreateDraft}
          onCancel={catalog.closeCreatePanel}
          onCreate={() => { void catalog.create(); }}
        />
        <div className={styles.globalCatalogLayout}>
          <PushEvaluatorCatalogTable
            items={catalog.items}
            selection={catalog.tableSelection}
            sortState={catalog.sortState}
            query={catalog.query}
            lifecycleFilter={catalog.lifecycleFilter}
            familyFilter={catalog.familyFilter}
            familyOptions={catalog.familyOptions}
            showFilters={catalog.showFilters}
            activeFilters={catalog.activeFilters}
            catalogIsError={catalog.catalog.isError}
            catalogError={catalog.catalog.error}
            actionError={catalog.catalogActionError}
            actionNotice={catalog.catalogActionNotice}
            isLoading={catalog.catalog.isLoading}
            isFetching={catalog.catalog.isFetching}
            selectedCode={catalog.selectedCode}
            processingEvaluatorCode={catalog.processingEvaluatorCode}
            onSort={catalog.handleSort}
            onUpdateContext={catalog.updateCatalogContext}
            onToggleFilters={catalog.toggleFilters}
            getPageHref={catalog.getPageHref}
            onOpenPage={item => {
              void catalog.openPage(catalog.getPageHref(item));
            }}
            onSelect={item => { void catalog.select(item); }}
            getContextMenuItems={catalog.getContextMenuItems}
            onRefresh={() => { void catalog.catalog.refetch(); }}
          />
          <PushEvaluatorDetailsDrawer
            open={Boolean(catalog.selectedCode)}
            projectId={catalog.projectId}
            evaluator={catalog.selected}
            evaluatorCode={catalog.selectedCode}
            evaluatorVersionId={catalog.selectedVersionId}
            canManageGlobalCatalog={canManageGlobalCatalog}
            loading={catalog.catalog.isLoading}
            restoreFocusTarget={catalog.restoreSelectedRowFocus}
            onClose={catalog.closeDetail}
            pageHref={catalog.selected ? catalog.getPageHref(catalog.selected) : undefined}
            onOpenPage={href => { void catalog.openPage(href); }}
            previous={{
              disabled: catalog.selectedIndex <= 0,
              onClick: () => catalog.selectByIndex(catalog.selectedIndex - 1),
            }}
            next={{
              disabled: catalog.selectedIndex < 0
                || catalog.selectedIndex >= catalog.items.length - 1,
              onClick: () => catalog.selectByIndex(catalog.selectedIndex + 1),
            }}
            onEvaluatorVersionChange={catalog.changeEvaluatorVersion}
            onEvaluatorChanged={catalog.handleEvaluatorChanged}
            onDirtyChange={catalog.setDetailDirty}
          />
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorLibraryWorkspace;
