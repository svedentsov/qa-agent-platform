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
      /\.attachment\s*\{[^}]*width:\s*100%;[^}]*margin:\s*0;[^}]*padding:\s*8px;[^}]*border:\s*0;[^}]*border-radius:\s*8px;[^}]*background:\s*transparent;/s,
    );
    expect(attachmentCss).toMatch(
      /\.attachment::before\s*\{[^}]*position:\s*absolute;[^}]*inset:\s*0;[^}]*border:\s*1px solid hsl\(var\(--info\)\);[^}]*border-radius:\s*inherit;[^}]*opacity:\s*0;[^}]*pointer-events:\s*none;/s,
    );
    expect(attachmentCss).toMatch(
      /\.attachment:hover::before,[\s\S]*\.attachment:focus-within::before\s*\{[^}]*opacity:\s*1;/s,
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

  it('lets the drawer own the only vertical scroll and keeps an 8px content rhythm', () => {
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
      /\.content\s*\{[^}]*--details-drawer-content-padding:\s*8px;[^}]*gap:\s*8px;[^}]*padding:\s*8px 8px 0;/s,
    );
    expect(detailsDrawerCss).toMatch(
      /\.drawer\[data-variant='peek'\]\s+\.drawerHeader\s*\{[^}]*padding-inline:\s*var\(--details-drawer-peek-header-padding-inline,\s*16px 8px\);/s,
    );
    expect(drawerCss).toMatch(
      /\.drawerShell\s*\{[^}]*--details-drawer-peek-header-padding-inline:\s*8px;/s,
    );
  });

  it('uses an outlined sticky toolbar and an unframed 8px editor body', () => {
    expect(editorCss).toMatch(
      /\.editor\s*\{[^}]*overflow:\s*visible;[^}]*border:\s*0;[^}]*border-radius:\s*0;/s,
    );
    expect(toolbarCss).toMatch(
      /\.toolbar\[data-sticky='true'\]\s*\{[^}]*position:\s*sticky;[^}]*inset-block-start:\s*0;[^}]*z-index:\s*4;[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);[^}]*border-radius:\s*8px;/s,
    );
    expect(knowledgeEditorCss).toMatch(
      /\.editorWrapperContentHeight\s+\.contentEditable\s*\{[^}]*min-height:\s*260px;[^}]*padding-inline:\s*8px;[^}]*padding-bottom:\s*16px;/s,
    );
    expect(catalogCss).toMatch(
      /\.embeddedEditor\s+\.editorHeader\s*\{[^}]*padding-inline:\s*0;/s,
    );
    expect(editorCss).toMatch(
      /\.heading\s*\{[^}]*padding-inline:\s*0;/s,
    );
    expect(catalogCss).toMatch(
      /\.definitionFields\s*\{[^}]*gap:\s*8px;/s,
    );
    expect(catalogCss).toMatch(
      /\.definitionField\s*\{[^}]*gap:\s*6px;/s,
    );
    expect(catalogCss).toMatch(
      /\.definitionField\s*>\s*input\s*\{[^}]*padding-inline:\s*8px;/s,
    );
    expect(catalogCss).toMatch(
      /\.definitionField\s*>\s*textarea\s*\{[^}]*padding-inline:\s*8px;/s,
    );
  });

  it('uses the structural marker as a full-width atomic editor block', () => {
    expect(attachmentCss).toMatch(
      /\.marker\s*\{[^}]*display:\s*block;[^}]*width:\s*100%;[^}]*min-width:\s*0;/s,
    );
  });
});
