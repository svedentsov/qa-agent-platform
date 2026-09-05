import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const editorCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushEvaluatorInstructionEditor.module.css'),
  'utf8',
);
const attachmentCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushEvaluatorReferenceAttachment.module.css'),
  'utf8',
);
const floatingActionGroupCss = readFileSync(
  join(process.cwd(), 'src/components/shared/molecules/FloatingActionGroup.module.css'),
  'utf8',
);
const chatMessageCss = readFileSync(
  join(process.cwd(), 'src/features/chat/components/ChatMessage.module.css'),
  'utf8',
);
const knowledgeEditorCss = readFileSync(
  join(process.cwd(), 'src/features/knowledge/components/editor/KnowledgeEditor.module.css'),
  'utf8',
);
const markdownSurfaceCss = readFileSync(
  join(process.cwd(), 'src/components/shared/atoms/MarkdownSurface.css'),
  'utf8',
);
const toolbarCss = readFileSync(
  join(process.cwd(), 'src/features/knowledge/components/editor/EditorToolbar.module.css'),
  'utf8',
);
const drawerCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushEvaluatorDetailsDrawer.module.css'),
  'utf8',
);
const catalogCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushGlobalEvaluatorCatalogPage.module.css'),
  'utf8',
);
const detailsDrawerCss = readFileSync(
  join(process.cwd(), 'src/components/details-drawer/DetailsDrawer.module.css'),
  'utf8',
);

describe('PushEvaluatorInstructionEditor reference resource styles', () => {
  it('frames dictionary attachments only on hover or keyboard focus', () => {
    expect(attachmentCss).toMatch(
      /\.attachment\s*\{[^}]*width:\s*100%;[^}]*margin:\s*0;[^}]*padding:\s*4px 0 0;[^}]*border:\s*0;[^}]*border-radius:\s*8px;[^}]*background:\s*transparent;/s,
    );
    expect(attachmentCss).toMatch(
      /\.attachment::before\s*\{[^}]*position:\s*absolute;[^}]*inset-block:\s*0;[^}]*inset-inline:\s*-8px;[^}]*border:\s*1px solid hsl\(var\(--info\)\);[^}]*border-radius:\s*inherit;[^}]*opacity:\s*0;[^}]*pointer-events:\s*none;/s,
    );
    expect(attachmentCss).toMatch(
      /\.attachment:hover::before,[\s\S]*\.attachment:focus-within::before\s*\{[^}]*opacity:\s*1;/s,
    );
    expect(attachmentCss).toMatch(
      /\.header\s*>\s*\.title\s*\{[^}]*margin:\s*0;[^}]*line-height:\s*18px;/s,
    );
  });

  it('uses the shared table-style action plaque inside the attachment', () => {
    expect(floatingActionGroupCss).toMatch(
      /\.group\s*\{[^}]*position:\s*absolute;[^}]*inset-block-start:\s*4px;[^}]*inset-inline-end:\s*8px;[^}]*gap:\s*4px;[^}]*padding:\s*2px;[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*8px;[^}]*background:\s*hsl\(var\(--card\)\);[^}]*opacity:\s*0;[^}]*pointer-events:\s*none;/s,
    );
    expect(floatingActionGroupCss).toMatch(
      /box-shadow:\s*0 3px 8px -5px hsl\(var\(--foreground\) \/ 0\.22\),\s*0 1px 3px hsl\(var\(--foreground\) \/ 0\.08\);/s,
    );
    expect(attachmentCss).toMatch(
      /\.attachment:hover\s+\.buttonGroup,[\s\S]*\.attachment:focus-within\s+\.buttonGroup\s*\{[^}]*opacity:\s*1;[^}]*pointer-events:\s*auto;/s,
    );
    expect(chatMessageCss).toMatch(
      /\.markdownTableFrame:hover\s+\.markdownTableActions,[\s\S]*\.markdownTableFrame:focus-within\s+\.markdownTableActions\s*\{[^}]*opacity:\s*1;[^}]*pointer-events:\s*auto;/s,
    );
    expect(attachmentCss).not.toMatch(/\.buttonGroup\s*\{[^}]*transform:/s);
  });

  it('keeps the plaque overlaid in hybrid Chrome and preserves mobile targets', () => {
    expect(attachmentCss).not.toMatch(
      /@media[^{]*\(pointer:\s*coarse\)[\s\S]*\.buttonGroup\s*\{[^}]*position:\s*static;/s,
    );
    expect(attachmentCss).toMatch(
      /@media\s*\(max-width:\s*760px\)\s*\{[\s\S]*data-table-toolbar-button='true'[^}]*width:\s*44px;[^}]*min-width:\s*44px;[^}]*height:\s*44px;/s,
    );
  });

  it('uses the reusable compact editor toolbar contract', () => {
    expect(toolbarCss).toMatch(
      /\.toolbar\[data-density='compact'\]\s*\{[^}]*gap:\s*2px;[^}]*height:\s*32px;[^}]*min-height:\s*32px;[^}]*overflow-x:\s*auto;/s,
    );
    expect(toolbarCss).toMatch(
      /\.toolbar\[data-density='compact'\]\s+\.toolbarButton\s*\{[^}]*width:\s*28px;[^}]*height:\s*28px;/s,
    );
    expect(editorCss).toMatch(
      /\.referenceMenu\s*>\s*button\s*\{[^}]*height:\s*28px;[^}]*min-height:\s*28px;/s,
    );
  });

  it('lets the drawer own the only vertical scroll and keeps an 8px horizontal gutter', () => {
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight\s*\{[^}]*height:\s*auto;[^}]*overflow:\s*visible;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight\s+\.editorBody\s*\{[^}]*height:\s*auto;[^}]*overflow:\s*visible;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight\s+\.editorContainer,[\s\S]*\.editorWrapperContentHeight\s+\.editorInner\s*\{[^}]*box-sizing:\s*border-box;[^}]*width:\s*100%;[^}]*max-width:\s*100%;[^}]*height:\s*auto;[^}]*min-height:\s*0;[^}]*flex:\s*1\s+1\s+0%;[^}]*overflow:\s*visible;/s,
    );
    expect(editorCss).toMatch(
      /data-knowledge-editor-scroll='true'\]\)\s*\{[^}]*box-sizing:\s*border-box;[^}]*width:\s*100%;[^}]*max-width:\s*100%;[^}]*min-width:\s*0;[^}]*height:\s*auto;[^}]*max-height:\s*none;[^}]*overflow:\s*visible;/s,
    );
    expect(attachmentCss).toMatch(
      /\.tableViewport\s*\{[^}]*width:\s*100%;[^}]*min-width:\s*0;[^}]*overflow-x:\s*auto;[^}]*overflow-y:\s*hidden;/s,
    );
    expect(drawerCss).toMatch(
      /\.content\s*\{[^}]*--details-drawer-content-padding:\s*8px;[^}]*gap:\s*8px;[^}]*padding:\s*16px 8px 8px;/s,
    );
    expect(detailsDrawerCss).toMatch(
      /\.drawer\[data-variant='peek'\]\s+\.drawerHeader\s*\{[^}]*padding-inline:\s*8px;/s,
    );
    expect(detailsDrawerCss).toMatch(
      /\.peekHeader\s*\{[^}]*display:\s*flex;[^}]*align-items:\s*center;[^}]*gap:\s*8px;/s,
    );
    expect(detailsDrawerCss).toMatch(
      /\.peekHeaderMetadata\s*\{[^}]*grid-auto-flow:\s*column;[^}]*grid-template-rows:\s*auto auto;/s,
    );
    expect(drawerCss).not.toMatch(
      /\.(drawerShell|peekTitle|drawerTitle|headerParameters)\s*\{/s,
    );
  });

  it('frames the editor like a form control and keeps an 8px body inset', () => {
    expect(editorCss).toMatch(
      /\.editor\s*\{[^}]*box-sizing:\s*border-box;[^}]*overflow:\s*hidden;[^}]*border:\s*1px solid hsl\(var\(--input\)\);[^}]*border-radius:\s*var\(--radius\);[^}]*background:\s*hsl\(var\(--background\)\);[^}]*box-shadow:\s*none;/s,
    );
    expect(editorCss).toMatch(
      /\.editor:hover,\s*\.editor:focus-within\s*\{[^}]*border-color:\s*hsl\(var\(--ring\)\);/s,
    );
    expect(editorCss).toMatch(
      /\.editor\s+:global\(\[role='toolbar'\]\)\s*\{[^}]*border-top:\s*0;[^}]*border-right:\s*0;[^}]*border-bottom:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-left:\s*0;[^}]*border-radius:\s*0;/s,
    );
    expect(toolbarCss).toMatch(
      /\.toolbar\s*\{[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*var\(--radius\);/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight\s+\.contentEditable\s*\{[^}]*min-height:\s*260px;[^}]*padding:\s*8px 8px 24px;/s,
    );
    expect(catalogCss).toMatch(
      /\.embeddedEditor\s+\.editorHeader\s*\{[^}]*padding-inline:\s*0;/s,
    );
    expect(editorCss).toMatch(
      /\.heading\s*\{[^}]*padding-inline:\s*0;/s,
    );
    expect(catalogCss).toMatch(
      /\.definitionFields\s*\{[^}]*gap:\s*var\(--form-field-stack-gap\);/s,
    );
    expect(catalogCss).toMatch(
      /\.editorHeader\s*\{[^}]*gap:\s*var\(--form-field-stack-gap\);/s,
    );
    expect(catalogCss).not.toMatch(/\.definitionField\s*\{/s);
  });

  it('typesets authored Markdown as a dense readable document', () => {
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapper\s*\{[^}]*--knowledge-editor-body-font-size:\s*var\(--font-size-sm,\s*0\.875rem\);[^}]*--knowledge-editor-body-line-height:\s*1\.62;[^}]*--knowledge-editor-heading-1-font-size:\s*1\.125rem;[^}]*--knowledge-editor-heading-2-font-size:\s*1rem;[^}]*--knowledge-editor-heading-following-gap:\s*4px;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight \.contentEditable\s*\{[^}]*min-height:\s*260px;[^}]*padding:\s*8px 8px 24px;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /h2,[\s\S]*:global\(\.editor-heading-h2\)[\s\S]*\{[^}]*margin-block:\s*20px var\(--knowledge-editor-heading-following-gap\);[^}]*font-weight:\s*650;/s,
    );
    expect(editorCss).not.toMatch(
      /--knowledge-editor-|:global\(\.markdown-surface|data-table-document/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.markdown-surface \.data-table-document\.data-table-document\s*\{[^}]*display:\s*block;[^}]*overflow-x:\s*auto;[^}]*overflow-y:\s*hidden;[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*var\(--radius\);[^}]*table-layout:\s*auto\s*!important;[^}]*font-size:\s*var\(--data-table-cell-font-size\);[^}]*line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.data-table-document\.data-table-document \.editor-table-cell\s*\{[^}]*min-width:\s*0\s*!important;[^}]*height:\s*var\(--table-row-height\);[^}]*padding:\s*0 4px;[^}]*border-bottom:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*white-space:\s*nowrap;[^}]*overflow-wrap:\s*normal;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.data-table-document\.data-table-document \.editor-table-cell-header\s*\{[^}]*height:\s*var\(--table-row-height\);[^}]*background:\s*hsl\(var\(--background\)\);[^}]*font-size:\s*0\.8rem;[^}]*line-height:\s*1\.25;[^}]*white-space:\s*nowrap;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.editor-table-cell > \.editor-paragraph\s*\{[^}]*margin:\s*0;[^}]*min-height:\s*0;[^}]*line-height:\s*inherit;[^}]*white-space:\s*nowrap;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.editor-table-cell > \.editor-paragraph \+ \.editor-paragraph\s*\{[^}]*margin-block-start:\s*2px;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.editor-table-row:has\([\s\S]*\.editor-paragraph \+ \.editor-paragraph[\s\S]*\)\s*> \.editor-table-cell\s*\{[^}]*height:\s*auto;[^}]*padding-block:\s*2px;[^}]*vertical-align:\s*top;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /background-attachment:\s*local, local, scroll, scroll;[^}]*background-size:\s*28px 100%, 28px 100%, 12px 100%, 12px 100%;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapper\s+:global\(\.data-table-document\.data-table-document\)\s*\{[^}]*display:\s*table;[^}]*width:\s*100%\s*!important;[^}]*overflow:\s*hidden;[^}]*table-layout:\s*auto\s*!important;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.data-table-document\.data-table-document:has\([\s\S]*:nth-child\(5\):last-child[\s\S]*\)[\s\S]*\{[^}]*table-layout:\s*fixed\s*!important;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.data-table-document\.data-table-document[\s\S]*\.editor-table-cell[\s\S]*\)\s*\{[^}]*height:\s*auto\s*!important;[^}]*padding:\s*6px 8px;[^}]*white-space:\s*normal\s*!important;[^}]*overflow-wrap:\s*anywhere\s*!important;/s,
    );
    expect(chatMessageCss).toMatch(
      /\.markdownTableFrame\s*\{[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*var\(--radius\);[^}]*font-size:\s*var\(--data-table-cell-font-size\);[^}]*line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(attachmentCss).toMatch(
      /\.tableViewport\s*\{[^}]*box-sizing:\s*border-box;[^}]*min-height:\s*0;[^}]*margin:\s*0;[^}]*overflow-x:\s*auto;[^}]*overflow-y:\s*hidden;[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*var\(--radius\);[^}]*background:\s*hsl\(var\(--card\)\);/s,
    );
    expect(attachmentCss).toMatch(
      /\.table\.table\s*\{[^}]*box-sizing:\s*border-box;[^}]*margin:\s*0;[^}]*border:\s*0;[^}]*border-radius:\s*0;[^}]*border-collapse:\s*separate;[^}]*table-layout:\s*auto;[^}]*background:\s*hsl\(var\(--card\)\);[^}]*font-size:\s*var\(--data-table-cell-font-size\);[^}]*font-variant:\s*normal;[^}]*line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(attachmentCss).toMatch(
      /\.table\.table th\s*\{[^}]*height:\s*var\(--table-row-height\);[^}]*padding-block:\s*0;[^}]*font-size:\s*0\.8rem;[^}]*line-height:\s*1\.25;[^}]*vertical-align:\s*middle;[^}]*white-space:\s*nowrap;[^}]*word-break:\s*normal;[^}]*overflow-wrap:\s*normal;/s,
    );
    expect(attachmentCss).toMatch(
      /\.table\.table th,[\s\S]*\.table\.table td\s*\{[^}]*padding:\s*6px 8px;[^}]*border:\s*0;[^}]*border-bottom:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*white-space:\s*normal;[^}]*word-break:\s*normal;[^}]*overflow-wrap:\s*anywhere;/s,
    );
    expect(attachmentCss).toMatch(
      /\.table\.table \.summaryCell\s*\{[^}]*height:\s*var\(--table-row-height\);[^}]*padding-block:\s*0;[^}]*vertical-align:\s*middle;[^}]*white-space:\s*nowrap;/s,
    );
    expect(attachmentCss).toMatch(
      /\.summaryAction\s*\{[^}]*appearance:\s*none;[^}]*display:\s*inline-block;[^}]*max-width:\s*100%;[^}]*color:\s*hsl\(var\(--link-foreground\)\);[^}]*text-overflow:\s*ellipsis;[^}]*text-underline-offset:\s*2px;[^}]*white-space:\s*nowrap;[^}]*cursor:\s*pointer;/s,
    );
    expect(attachmentCss).toMatch(
      /\.summaryAction:hover\s*\{[^}]*color:\s*hsl\(var\(--link-foreground-hover\)\);[^}]*text-decoration:\s*underline;/s,
    );
  });

  it('preserves compact mobile rhythm in the shared editor styles', () => {
    expect(knowledgeEditorCss).toMatch(
      /@media\s*\(max-width:\s*768px\)\s*\{[\s\S]*\.editorWrapperContentHeight \.contentEditable\s*\{[^}]*padding:\s*8px 8px 20px;/s,
    );
    expect(markdownSurfaceCss).toMatch(
      /\.markdown-surface \.data-table-document\.data-table-document\s*\{[^}]*overflow-x:\s*auto;[^}]*overscroll-behavior-inline:\s*contain;/s,
    );
  });

  it('uses the structural marker as a full-width atomic editor block', () => {
    expect(attachmentCss).toMatch(
      /\.marker\s*\{[^}]*display:\s*block;[^}]*width:\s*100%;[^}]*min-width:\s*0;/s,
    );
  });
});
