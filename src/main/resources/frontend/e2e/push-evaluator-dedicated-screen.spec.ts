import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';
import { resolve } from 'node:path';
import { mkdir } from 'node:fs/promises';
import { E2E_AUTH_PROFILE } from './fixtures/auth-session-mock';
import { diagnosticBudget, diagnosticId, diagnosticRun, diagnosticResults, diagnosticResultEnvelope } from '../src/features/push-quality/pushEvaluatorDiagnosticFixtures.testSupport';
import type { DiagnosticRun } from '../src/features/push-quality/pushEvaluatorDiagnosticApi';
import { diagnosticHistoryEntry, evaluatorHistoryPage, profileHistoryEntry } from '../src/features/push-quality/pushEvaluatorHistoryFixtures.testSupport';
import { diagnosticAttempts, diagnosticAttemptContext, diagnosticAttemptValues } from '../src/features/push-quality/pushEvaluatorDiagnosticAttemptFixtures.testSupport';
import { attemptExchange, exchangeContext } from '../src/features/push-quality/pushEvaluatorAttemptExchangeFixtures.testSupport';
import type { AttemptExchangeContext } from '../src/features/push-quality/pushEvaluatorAttemptExchangeApi';

for (const source of ['PROFILE', 'EVALUATOR_TEST'] as const) {
  for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }, { name: 'wide', width: 1920, height: 1080 }]) {
    test(`${source} ${viewport.name} exact exchange opens only by request`, async ({ page }) => {
      test.setTimeout(60_000); await page.setViewportSize(viewport); await install(page, true);
      const writes: string[] = [], exchangeReads: string[] = [], bulkReads: string[] = [], errors: string[] = [];
      page.on('pageerror', error => errors.push(error.message));
      page.on('request', request => { if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method())) writes.push(request.method() + ' ' + new URL(request.url()).pathname); });
      const run: DiagnosticRun = { ...diagnosticRun('COMPLETED'), projectId, evaluatorCode, evaluatorVersionId: oldVersionId, evaluatorVersion: 1 };
      run.items[0].frozenOrdinal = 17;
      const diagnostic = diagnosticAttempts(run);
      diagnostic.attempts.forEach(attempt => attempt.subjects.forEach(subject => { subject.sourceState = 'AVAILABLE'; }));
      const diagnosticContext = diagnosticAttemptContext(diagnostic);
      const context: AttemptExchangeContext = source === 'EVALUATOR_TEST'
        ? { ...diagnosticContext, source, taskType: diagnostic.attempts[0].taskType, subjectCount: diagnostic.attempts[0].subjects.length }
        : { ...exchangeContext(source), projectId, evaluatorCode, evaluatorVersionId: versionId,
          subject: { ...exchangeContext(source).subject, evaluatorCode, evaluatorVersionId: versionId } };
      const saved = attemptExchange(context);
      saved.request.text = '[system]\nСинтетический пример. Проверь ясность сообщения и верни оценку с обоснованием.\n[user]\n'
        + JSON.stringify({ title: 'Доставка продуктов к ужину', description: 'Выберите продукты — привезём к удобному времени.', reference: 'reference-'.repeat(22) });
      saved.response.text = JSON.stringify({ score: 0, reason: 'Синтетический сохранённый ответ модели.', evidence: [] });
      const seeded = profileHistoryEntry({ projectId, evaluatorCode, evaluatorVersionId: versionId });
      const profile = { ...seeded, runId: context.runId, profileExecution: { ...seeded.profileExecution!, runId: context.runId,
        mechanisms: ['LLM'], semanticAttemptCount: 1, sharedSemanticTrace: true, totalRows: 2, processedRows: 2,
        inputTokens: 120, outputTokens: 0, latencyMillis: 400,
        runHref: `/ai-agent-testing/push-quality/${context.runId}?projectId=${projectId}` } };
      const profileSubjects = [context.subject, { ...context.subject, rowId: diagnosticId(141), rowEvaluationId: diagnosticId(142), rowNumber: 2, itemRef: 'row:2.member' }];
      let failNext = false;
      await page.route('**/api/v1/**', async route => {
        const path = new URL(route.request().url()).pathname;
        const respond = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify(body) });
        if (path === '/api/v1/auth/me') return respond({ user: { ...E2E_AUTH_PROFILE, roles: ['ROLE_USER'],
          permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_LLM_TRACE_READ'] } });
        if (path.endsWith('/history')) return respond(evaluatorHistoryPage(source === 'PROFILE' ? [profile] : [diagnosticHistoryEntry(run)]));
        if (path.endsWith('/exchange')) {
          exchangeReads.push(path); expect(route.request().method()).toBe('GET');
          expect(path).toBe(`/api/v1/projects/${projectId}/push-evaluators/${evaluatorCode}/${source === 'PROFILE' ? 'executions' : 'versions/' + oldVersionId + '/test-runs'}/${context.runId}/attempts/${context.attemptId}/members/${encodeURIComponent(context.subject.itemRef)}/exchange`);
          if (failNext) { failNext = false; return respond({ secret: 'MUST_NOT_REACH_SCREEN' }, 503); }
          return respond(saved);
        }
        if (path.includes(`/attempts/${context.attemptId}/members/`) && path.endsWith('/result')) return respond(diagnosticAttemptValues({ ...context,
          stageResultId: source === 'EVALUATOR_TEST' ? diagnosticContext.stageResultId : diagnosticId(140) }));
        if (source === 'EVALUATOR_TEST' && path.includes('/test-runs/')) {
          if (path.endsWith('/attempts')) return respond(diagnostic);
          return respond(path.endsWith('/results') ? diagnosticResults(run) : run);
        }
        if (source === 'PROFILE' && path.endsWith(`/executions/${context.runId}/results`)) return respond({
          contractVersion: 'push-evaluator-execution-history-v1', execution: profile.profileExecution,
          rows: profileSubjects.map(subject => ({ rowId: subject.rowId, rowNumber: subject.rowNumber, sourceState: 'AVAILABLE',
            result: { ...diagnosticResultEnvelope({ ...run, evaluatorVersionId: versionId, evaluatorVersion: 2 }), score: 0.8, rawScore: 0.8 }, findings: [] })),
          attemptLineage: [{ attemptId: context.attemptId, taskType: context.taskType, status: 'COMPLETED', startedAt: saved.startedAt,
            completedAt: saved.completedAt, members: [{ evaluatorVersionId: versionId }], subjects: profileSubjects,
            stageResultId: diagnosticId(140), rowResultLineageStatus: 'RESULTS_RECORDED', unavailableReason: null }],
        });
        if (path.endsWith(`/executions/${context.runId}`)) { bulkReads.push(path); return respond({}, 500); }
        return route.fallback();
      });
      await page.goto(detailPath.replace('tab=definition', 'tab=executions'));
      const history = page.getByRole('region', { name: 'История вызовов проверки', exact: true });
      await history.getByRole('button', { name: `${source === 'PROFILE' ? 'Открыть запуск' : 'Открыть пробный запуск'} ${context.runId}`, exact: true }).click();
      if (source === 'PROFILE') await history.locator(`#history-result-row-${context.subject.rowId} > summary`).click();
      else {
        await history.getByRole('button', { name: 'Строка 17 · Завершена', exact: true }).click();
        await history.getByRole('button', { name: 'Показать попытки модели' }).click();
      }
      await history.getByRole('button', { name: `Открыть попытку 1 для строки ${source === 'PROFILE' ? 1 : 17}`, exact: true }).click();
      const membership = history.getByRole('region', { name: 'Связи строк и попыток', exact: true });
      const values = membership.getByRole('region', { name: 'Сохранённый результат участника', exact: true });
      await expect(values.getByText('0', { exact: true })).toBeVisible(); expect(exchangeReads).toEqual([]); expect(bulkReads).toEqual([]);
      const disclosure = membership.getByRole('region', { name: 'Запрос и ответ выбранной попытки', exact: true });
      const show = disclosure.getByRole('button', { name: 'Показать запрос и ответ', exact: true });
      await show.focus(); await page.keyboard.press('Enter');
      const request = disclosure.getByRole('region', { name: 'Запрос к модели', exact: true });
      const response = disclosure.getByRole('region', { name: 'Ответ модели', exact: true });
      await expect(request).toContainText('Синтетический пример'); await expect(response).toContainText('"score": 0');
      // The dev StrictMode mount may abort and restart the same safe GET; neither request precedes the click.
      expect(exchangeReads.length).toBeGreaterThanOrEqual(1); expect(new Set(exchangeReads).size).toBe(1);
      await disclosure.getByRole('button', { name: 'Текущий вид: С форматированием (Markdown). Переключить на исходный текст', exact: true }).click();
      expect(await request.textContent()).toBe(saved.request.text);
      await disclosure.getByRole('button', { name: 'Включить перенос строк: Запрос к модели' }).click(); await expect(request).toHaveAttribute('data-wrap-lines', 'true');
      await disclosure.getByRole('button', { name: 'Текущий вид: С форматированием. Переключить на исходный текст', exact: true }).click(); expect(await response.textContent()).toBe(saved.response.text);
      await disclosure.getByRole('button', { name: 'Включить перенос строк: Ответ модели' }).click();
      const separator = disclosure.getByRole('separator', { name: 'Изменить соотношение ширины запроса и ответа модели' });
      if (viewport.name === 'wide') await expect(separator).toBeVisible();
      if (await separator.isVisible()) {
        await separator.focus(); await page.keyboard.press('ArrowRight'); await expect(separator).toHaveAttribute('aria-valuenow', '55');
        await page.keyboard.press('Home'); await expect(separator).toHaveAttribute('aria-valuenow', '25');
        await separator.dblclick(); await expect(separator).toHaveAttribute('aria-valuenow', '50');
      }
      await disclosure.getByRole('button', { name: 'Скрыть запрос и ответ' }).focus();
      await disclosure.evaluate(element => element.scrollIntoView({ block: 'start' }));
      const bounds = await disclosure.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
        documentWidth: document.documentElement.clientWidth, documentScroll: document.documentElement.scrollWidth,
        buttons: [...element.querySelectorAll('button')].map(button => ({ label: button.getAttribute('aria-label') ?? button.textContent, height: button.getBoundingClientRect().height })) }));
      expect(bounds.scroll).toBeLessThanOrEqual(bounds.width + 1); expect(bounds.documentScroll).toBeLessThanOrEqual(bounds.documentWidth + 1);
      if (viewport.name === 'mobile') expect(bounds.buttons.every(button => button.height >= 44)).toBe(true);
      const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/exact-exchange-viewer', process.env.EXCHANGE_REVIEW_ROUND ?? 'round1');
      await mkdir(directory, { recursive: true }); await page.screenshot({ path: resolve(directory, `${source}-${viewport.name}.png`), fullPage: false });
      const a11y = await new AxeBuilder({ page }).include('[aria-label="Запрос и ответ выбранной попытки"]').withTags(['wcag2a', 'wcag2aa']).analyze();
      expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
      failNext = true; await disclosure.getByRole('button', { name: 'Обновить запрос и ответ' }).click();
      await expect(disclosure.getByText('Запрос и ответ недоступны', { exact: true })).toBeVisible(); await expect(request).toHaveCount(0);
      await expect(page.getByText('MUST_NOT_REACH_SCREEN')).toHaveCount(0);
      await disclosure.getByRole('button', { name: 'Повторить чтение запроса и ответа' }).click(); await expect(request).toContainText('Синтетический пример');
      await disclosure.getByRole('button', { name: 'Скрыть запрос и ответ' }).click(); await expect(show).toBeFocused(); await expect(request).toHaveCount(0);
      await expect(values.getByText('0', { exact: true })).toBeVisible(); expect(writes).toEqual([]); expect(bulkReads).toEqual([]); expect(errors).toEqual([]);
      await test.info().attach('exact-exchange-viewer-evidence', { contentType: 'application/json', body: JSON.stringify({ synthetic: true, source, viewport,
        bounds, exchangeReads, bulkReads, writes, errors, explicitOnly: true, rawPreserved: true, keyboardDisclosure: true, retryIsRead: true, axeCriticalSerious: 0 }) });
    });
  }
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(viewport.name + ' diagnostic exact attempts preserve frozen rows, historical version and draft', async ({ page }) => {
    test.setTimeout(60_000); await page.setViewportSize(viewport);
    const { writes } = await install(page);
    const errors: string[] = [], reads: string[] = [], valueReads: string[] = [], allWrites: string[] = [];
    page.on('pageerror', error => errors.push(error.message));
    page.on('request', request => { if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method())) allWrites.push(request.method() + ' ' + new URL(request.url()).pathname); });
    const run: DiagnosticRun = { ...diagnosticRun('COMPLETED'), projectId, evaluatorCode, evaluatorVersionId: oldVersionId, evaluatorVersion: 1 };
    run.items[0].frozenOrdinal = 17;
    const metadata = diagnosticAttempts(run), rows = diagnosticResults(run);
    Object.assign(rows.items[0].result!, { score: 0.8, rawScore: 0.8, reason: 'Синтетический окончательный итог строки после повторов.' });
    let failNextValues = false;
    await page.route('**/api/v1/**', async route => {
      const request = route.request(), path = new URL(request.url()).pathname;
      const respond = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json',
        headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify(body) });
      if (path.endsWith('/semantic-budget')) return respond({ ...diagnosticBudget(), projectId });
      if (path.endsWith('/history')) return respond(evaluatorHistoryPage([diagnosticHistoryEntry(run)]));
      if (path.includes('/test-runs/')) {
        reads.push(path); expect(request.method()).toBe('GET'); expect(path).toContain('/versions/' + oldVersionId + '/test-runs/' + run.id);
        if (path.endsWith('/attempts')) return respond(metadata);
        if (path.includes('/attempts/')) {
          valueReads.push(path);
          if (failNextValues) { failNextValues = false; return respond({}, 503); }
          const index = metadata.attempts.findIndex(attempt => path.endsWith(`/attempts/${attempt.attemptId}/members/${encodeURIComponent(attempt.subjects[0].itemRef)}/result`));
          if (index < 0) return respond({}, 404);
          const value = diagnosticAttemptValues(diagnosticAttemptContext(metadata, index));
          if (index === 1) value.values = { outputSchemaVersion: 'configurable-evaluator-v1', rawScore: null, reason: null,
            outcome: 'ABSTAIN', reasonCode: null, rationaleCode: null, abstainReason: 'AMBIGUOUS_INPUT', evidence: [] };
          return respond(value);
        }
        return respond(path.endsWith('/results') ? rows : run);
      }
      if (path.includes('/executions/')) { reads.push(path); return respond({}, 500); }
      return route.fallback();
    });
    const selectTab = async (tab: 'definition' | 'executions') => {
      if (viewport.name === 'mobile') await page.getByRole('combobox', { name: 'Разделы проверки', exact: true }).selectOption(tab);
      else await page.getByRole('tab', { name: tab === 'definition' ? 'Определение' : 'История вызовов', exact: true }).click();
      await expect(page).toHaveURL(new RegExp('[?&]tab=' + tab + '(?:&|$)'));
    };
    await page.goto(detailPath + '&catalogQuery=Ясность');
    const editor = page.locator('[data-push-evaluator-instruction-editor="true"] [contenteditable="true"]');
    await expect(editor).toBeVisible(); await editor.click(); await page.keyboard.press('End'); await page.keyboard.type(' Попытки сохраняют мой черновик.');
    await selectTab('executions');
    const history = page.getByRole('region', { name: 'История вызовов проверки', exact: true });
    await history.getByRole('button', { name: 'Открыть пробный запуск ' + run.id, exact: true }).click();
    await history.getByRole('button', { name: 'Строка 17 · Завершена', exact: true }).click();
    const result = history.getByRole('region', { name: 'Сохранённые результаты пробного запуска' });
    await expect(result.getByText('0,8', { exact: true })).toBeVisible();
    expect(reads.some(path => path.includes('/attempts'))).toBe(false);
    await history.getByRole('button', { name: 'Показать попытки модели' }).click();
    const openFirst = history.getByRole('button', { name: 'Открыть попытку 1 для строки 17' });
    await expect(openFirst).toBeVisible(); expect(valueReads).toEqual([]); await openFirst.click();
    const membership = history.getByRole('region', { name: 'Связи строк и попыток', exact: true });
    const values = membership.getByRole('region', { name: 'Сохранённый результат участника' });
    await expect(membership.getByRole('heading', { name: 'Строки и результаты попыток', exact: true })).toBeFocused();
    await expect(membership.getByRole('heading', { name: 'Выбрана строка 17 · ' + evaluatorCode })).toBeVisible();
    await expect(values.getByText('0', { exact: true })).toBeVisible();
    await expect(membership.getByText('Источник: срок хранения истёк.', { exact: true })).toBeVisible();
    await expect(page).toHaveURL(new RegExp('evaluatorVersionId=' + versionId));
    await expect(page).toHaveURL(new RegExp('historyVersionId=' + oldVersionId));
    await expect(page).toHaveURL(new RegExp('historyItemId=' + run.items[0].itemId));
    await expect(page).toHaveURL(/memberId=row%3A1.member/);
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await values.getByText('Основания ответа · 1', { exact: true }).click();
    await expect(values.getByText('Синтетическая цитата сохранённой попытки', { exact: true })).toBeVisible();
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/diagnostic-attempts'); await mkdir(directory, { recursive: true });
    await membership.evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '.png'), fullPage: false });
    await membership.getByText('Идентификаторы связи', { exact: true }).click();
    await expect(membership.getByText(metadata.attempts[0].stageResultId!, { exact: true })).toBeVisible();
    const bounds = await membership.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
      documentWidth: document.documentElement.clientWidth, documentScroll: document.documentElement.scrollWidth }));
    expect(bounds.scroll).toBeLessThanOrEqual(bounds.width + 1); expect(bounds.documentScroll).toBeLessThanOrEqual(bounds.documentWidth + 1);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="История вызовов проверки"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
    await membership.getByRole('button', { name: 'К итогу строки 17' }).click();
    await expect(result.getByRole('heading', { name: 'Сохранённый результат', exact: true })).toBeFocused();
    expect(new URL(page.url()).searchParams.has('attemptId')).toBe(false); expect(new URL(page.url()).searchParams.has('memberId')).toBe(false);
    await expect(result.getByText('0,8', { exact: true })).toBeVisible();
    await history.getByRole('button', { name: 'Открыть попытку 2 для строки 17' }).click();
    await expect(values.getByText('Модель воздержалась от оценки', { exact: true })).toBeVisible();
    await expect(values.getByText('Неоднозначные исходные данные', { exact: true })).toBeVisible();
    await expect(values.getByText('Оценка модели (0–1)', { exact: true })).toHaveCount(0);
    await membership.evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '-categorical.png'), fullPage: false });
    failNextValues = true; await values.getByRole('button', { name: 'Обновить результат попытки' }).click();
    await expect(values.getByText('Не удалось прочитать результат попытки')).toBeVisible();
    await expect(values.getByText('Модель воздержалась от оценки', { exact: true })).toHaveCount(0);
    await values.getByRole('button', { name: 'Повторить чтение результата' }).click();
    await expect(values.getByText('Модель воздержалась от оценки', { exact: true })).toBeVisible();
    await selectTab('definition'); await expect(editor).toContainText('Попытки сохраняют мой черновик.');
    await selectTab('executions'); const exactUrl = page.url();
    // Reload deliberately discards only the unsaved synthetic editor draft.
    page.once('dialog', dialog => dialog.accept()); await page.reload();
    await expect(page).toHaveURL(exactUrl); await expect(values.getByText('Модель воздержалась от оценки', { exact: true })).toBeVisible();
    const readCount = valueReads.length;
    await page.goto(exactUrl.replace('memberId=row%3A1.member', 'memberId=foreign'));
    await expect(history.getByText('Участник вызова не найден')).toBeVisible(); expect(valueReads.length).toBe(readCount);
    await expect(values).toHaveCount(0);
    await page.goto(exactUrl.replace('&memberId=row%3A1.member', ''));
    await expect(history.getByText('Участник попытки не выбран')).toBeVisible(); expect(valueReads.length).toBe(readCount);
    await page.goto(detailPath.replace(versionId, oldVersionId) + '&panel=test-run&testRunId=' + run.id + '&testItemId=' + run.items[0].itemId);
    const testPanel = page.getByRole('region', { name: 'Пробный запуск проверки', exact: true });
    await expect(testPanel).toBeVisible();
    await expect(testPanel.getByRole('heading', { name: 'Запуск версии v1', exact: true })).toBeVisible();
    await testPanel.getByRole('button', { name: 'Открыть историю попыток', exact: true }).click();
    await expect(page).toHaveURL(/tab=executions/);
    await expect(result.getByText('0,8', { exact: true })).toBeVisible();
    const destination = new URL(page.url()).searchParams;
    expect(destination.get('runId')).toBe(run.id); expect(destination.get('historyRunType')).toBe('EVALUATOR_TEST');
    expect(destination.get('historyVersionId')).toBe(oldVersionId); expect(destination.get('historyItemId')).toBe(run.items[0].itemId);
    expect(destination.get('testRunId')).toBe(run.id); expect(destination.get('testItemId')).toBe(run.items[0].itemId);
    expect(destination.get('evaluatorVersionId')).toBe(oldVersionId); expect(destination.has('attemptId')).toBe(false);
    expect(reads.some(path => path.includes('/executions/'))).toBe(false);
    expect(writes).toEqual([]); expect(allWrites).toEqual([]); expect(errors).toEqual([]);
    await test.info().attach('diagnostic-exact-attempt-evidence', { contentType: 'application/json', body: JSON.stringify({
      synthetic: true, viewport, bounds, writes: allWrites, pageErrors: errors, profileReads: 0, metadataReads: reads.filter(path => path.endsWith('/attempts')).length,
      valueReads: valueReads.length, frozenOrdinal: 17, executionOrdinal: 1, zeroPreserved: true, finalRowScore: 0.8,
      lazyUntilSelection: true, categoricalNoSyntheticScore: true, readFailureRetry: true, exactReload: true,
      foreignMemberRejected: true, incompleteLinkRejected: true, dirtyDraftPreserved: true, testPanelHistoryLink: true, returnFocus: true, axeCriticalSerious: 0 }) });
  });
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(viewport.name + ' exact attempt membership and saved values reject foreign links', async ({ page }) => {
    test.setTimeout(60_000); await page.setViewportSize(viewport);
    const { writes } = await install(page, true);
    const errors: string[] = [], traces: string[] = [], valueReads: string[] = [];
    let failValues = false;
    page.on('pageerror', error => errors.push(error.message));
    const runId = diagnosticId(70), attemptId = diagnosticId(71), stageResultId = diagnosticId(72), sharedVersionId = diagnosticId(73);
    const seededProfile = profileHistoryEntry({ projectId, evaluatorCode, evaluatorVersionId: versionId });
    const profile = { ...seededProfile, runId, profileExecution: { ...seededProfile.profileExecution!, runId,
      mechanisms: ['LLM'], totalRows: 2, processedRows: 2, sharedSemanticTrace: true, semanticAttemptCount: 1,
      inputTokens: 120, outputTokens: 30, latencyMillis: 100,
      runHref: `/ai-agent-testing/push-quality/${runId}?projectId=${projectId}` } };
    const rows = [1, 2].map(n => ({ rowId: diagnosticId(80 + n), rowNumber: n, sourceState: n === 1 ? 'AVAILABLE' : 'EXPIRED',
      result: { evaluatorCode, evaluatorVersionId: versionId, status: 'COMPLETED', score: n * 20,
        reason: 'Синтетический итог строки для проверки навигации.' }, findings: [] }));
    const subjects = rows.flatMap(row => [versionId, sharedVersionId].map((version, i) => ({
      rowEvaluationId: diagnosticId(row.rowNumber + 90), rowId: row.rowId, rowNumber: row.rowNumber,
      evaluatorCode: i === 0 ? evaluatorCode : 'E2E_OTHER_CHECK', evaluatorVersionId: version,
      itemRef: `member-${row.rowNumber}-${i}`, sourceState: row.sourceState,
    })));
    const lineage = [{ attemptId, status: 'COMPLETED', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      startedAt: profile.occurredAt, completedAt: profile.occurredAt,
      members: [versionId, sharedVersionId].map(evaluatorVersionId => ({ evaluatorVersionId })),
      subjects, stageResultId, rowResultLineageStatus: 'RESULTS_RECORDED', unavailableReason: null }];
    await page.route('**/api/v1/**', async route => {
      const path = new URL(route.request().url()).pathname;
      const respond = (body: unknown) => route.fulfill({ contentType: 'application/json', body: JSON.stringify(body) });
      if (path === '/api/v1/auth/me') return respond({ user: { ...E2E_AUTH_PROFILE, roles: ['ROLE_USER'],
        permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ', ...(viewport.name === 'desktop' ? ['PUSH_QUALITY_LLM_TRACE_READ'] : [])] } });
      if (path.endsWith('/history')) return respond(evaluatorHistoryPage([profile]));
      if (path.endsWith(`/executions/${runId}/results`)) return respond({ contractVersion: 'push-evaluator-execution-history-v1', execution: profile.profileExecution, rows, attemptLineage: lineage });
      if (path.includes(`/executions/${runId}/attempts/${attemptId}/members/`)) {
        expect(route.request().method()).toBe('GET'); valueReads.push(path);
        if (failValues) { failValues = false; return route.fulfill({ status: 503, body: '{}' }); }
        const member = subjects.find(subject => path.endsWith(`/members/${encodeURIComponent(subject.itemRef)}/result`));
        if (!member) return route.fulfill({ status: 404, body: '{}' });
        return respond({ contractVersion: 'push-evaluator-execution-history-v1', projectId, evaluatorCode,
          evaluatorVersionId: versionId, runId, attemptId, attemptStatus: 'COMPLETED', subject: member,
          stageResultId, resultStatus: 'AVAILABLE', unavailableReason: null,
          values: member.evaluatorVersionId === versionId ? { outputSchemaVersion: 'configurable-evaluator-score-v2', rawScore: 0,
            reason: 'Синтетический сохранённый ответ выбранного участника. Итог строки не подставляется.', outcome: null, reasonCode: null,
            rationaleCode: null, abstainReason: null,
            evidence: [{ field: 'title', quote: 'Синтетическая цитата результата попытки', occurrence: 1, startCodePoint: null, endCodePoint: null }] }
            : { outputSchemaVersion: 'configurable-evaluator-v1', rawScore: null, reason: null, outcome: 'ABSTAIN',
              reasonCode: null, rationaleCode: null, abstainReason: 'AMBIGUOUS_INPUT', evidence: [] } });
      }
      if (path.endsWith(`/executions/${runId}`)) {
        traces.push(path);
        return respond({ contractVersion: 'push-evaluator-execution-history-v1', execution: profile.profileExecution, rows: [],
          immutableSourceProjection: true, rawPushIncluded: false, providerPayloadIncluded: false, chainOfThoughtIncluded: false,
          llmExchanges: [{ attemptId, status: 'COMPLETED', taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', model: 'offline-fixture',
            promptVersion: 'fixture-v1', llmRequestText: 'Синтетический запрос общего вызова.', llmResponseText: 'Синтетический ответ.',
            unavailableReason: null, inputTokens: 120, outputTokens: 30, latencyMillis: 100, startedAt: profile.occurredAt, completedAt: profile.occurredAt }] });
      }
      return route.fallback();
    });
    await page.goto(detailPath.replace('tab=definition', 'tab=executions') + '&runId=' + runId);
    const history = page.getByRole('region', { name: 'История вызовов проверки', exact: true });
    await history.locator(`#history-result-row-${rows[1].rowId} > summary`).click();
    expect(valueReads).toEqual([]);
    await history.getByRole('button', { name: 'Открыть попытку 1 для строки 2' }).click();
    const membership = history.getByRole('region', { name: 'Связи строк и попыток', exact: true });
    await expect(membership.getByRole('heading', { name: 'Строки и результаты попыток', exact: true })).toBeFocused();
    await expect(membership.getByRole('heading', { name: 'Выбрана строка 2 · ' + evaluatorCode })).toBeVisible();
    await expect(page).toHaveURL(/memberId=member-2-0/);
    await expect(membership.getByText('Источник: срок хранения истёк.', { exact: true })).toBeVisible();
    const savedValues = membership.getByRole('region', { name: 'Сохранённый результат участника' });
    await expect(savedValues.getByText('0', { exact: true })).toBeVisible();
    await expect(savedValues.getByText('Оценка модели (0–1)', { exact: true })).toBeVisible();
    await savedValues.getByText('Основания ответа · 1', { exact: true }).click();
    await expect(savedValues.getByText('Синтетическая цитата результата попытки', { exact: true })).toBeVisible();
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/attempt-result-values');
    await mkdir(directory, { recursive: true });
    await membership.evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '.png'), fullPage: true });
    await membership.getByText('Идентификаторы связи', { exact: true }).click();
    await expect(membership.getByText(stageResultId, { exact: true })).toBeVisible();
    const bounds = await membership.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
      documentWidth: document.documentElement.clientWidth, documentScroll: document.documentElement.scrollWidth }));
    expect(bounds.scroll).toBeLessThanOrEqual(bounds.width + 1); expect(bounds.documentScroll).toBeLessThanOrEqual(bounds.documentWidth + 1);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="История вызовов проверки"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
    await membership.getByText('Идентификаторы связи', { exact: true }).click();
    await membership.getByRole('button', { name: 'Строка 2 · E2E_OTHER_CHECK', exact: true }).click();
    await expect(savedValues.getByText('Модель воздержалась от оценки', { exact: true })).toBeVisible();
    await expect(savedValues.getByText('Оценка модели (0–1)', { exact: true })).toHaveCount(0);
    await membership.evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '-categorical.png'), fullPage: true });
    await membership.getByRole('button', { name: 'Строка 2 · ' + evaluatorCode, exact: true }).click();
    await expect(savedValues.getByText('0', { exact: true })).toBeVisible();
    failValues = true;
    await savedValues.getByRole('button', { name: 'Обновить результат попытки', exact: true }).click();
    await expect(savedValues.getByText('Не удалось прочитать результат попытки', { exact: true })).toBeVisible();
    await expect(savedValues.getByText('0', { exact: true })).toHaveCount(0);
    await savedValues.getByRole('button', { name: 'Повторить чтение результата', exact: true }).click();
    await expect(savedValues.getByText('0', { exact: true })).toBeVisible();
    await membership.getByRole('button', { name: 'К итогу строки 2' }).click();
    await expect(history.locator(`#history-result-row-${rows[1].rowId} > summary`)).toBeFocused();
    await membership.getByRole('button', { name: 'Строка 1 · ' + evaluatorCode, exact: true }).click();
    await expect(page).toHaveURL(/memberId=member-1-0/);
    const exactUrl = page.url(); await page.reload();
    await expect(membership.getByRole('heading', { name: 'Выбрана строка 1 · ' + evaluatorCode })).toBeVisible();
    await expect(savedValues.getByText('0', { exact: true })).toBeVisible();
    await expect(page).toHaveURL(exactUrl);
    const beforeForeign = valueReads.length;
    const foreignUrl = new URL(exactUrl); foreignUrl.searchParams.set('memberId', 'foreign'); await page.goto(foreignUrl.toString());
    await expect(history.getByText('Участник вызова не найден', { exact: true })).toBeVisible();
    await expect(savedValues).toHaveCount(0); expect(valueReads.length).toBe(beforeForeign);
    await expect(history.getByText('Синтетический запрос общего вызова.', { exact: true })).toHaveCount(0);
    await membership.getByRole('button', { name: 'Строка 2 · ' + evaluatorCode, exact: true }).click();
    await expect(history.getByText('Синтетический запрос общего вызова.', { exact: true })).toHaveCount(0);
    expect(traces).toEqual([]);
    expect(errors).toEqual([]); expect(writes).toEqual([]);
    await test.info().attach('exact-attempt-values-evidence', { contentType: 'application/json', body: JSON.stringify({
      synthetic: true, viewport, bounds, writes, pageErrors: errors, traceReads: traces.length, physicalAttempts: 1, subjects: 4,
      valueReads: valueReads.length, zeroPreserved: true, categoricalNoSyntheticScore: true, lazyUntilSelection: true,
      readFailureRetry: true, exactReload: true, foreignMemberRejected: true, axeCriticalSerious: 0 }) });
  });
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(viewport.name + ' unified history reads exact diagnostics and keeps the editor draft', async ({ page }) => {
    test.setTimeout(60_000); await page.setViewportSize(viewport);
    const { writes } = await install(page);
    const errors: string[] = [], reads: string[] = []; page.on('pageerror', error => errors.push(error.message));
    const savedRun: DiagnosticRun = { ...diagnosticRun('COMPLETED'), projectId, evaluatorCode, evaluatorVersionId: oldVersionId, evaluatorVersion: 1 };
    const failedRun: DiagnosticRun = { ...diagnosticRun('FAILED'), projectId, evaluatorCode, evaluatorVersionId: oldVersionId, evaluatorVersion: 1,
      id: diagnosticId(11), items: [{ ...diagnosticRun('FAILED').items[0], startedAt: null, failureCode: 'TEST_SOURCE_INPUT_UNAVAILABLE' }] };
    const completed = diagnosticHistoryEntry(savedRun), failed = diagnosticHistoryEntry(failedRun), profile = profileHistoryEntry({ projectId, evaluatorCode, evaluatorVersionId: versionId });
    let failHistory = false;
    await page.route('**/api/v1/**', async route => {
      const request = route.request(), url = new URL(request.url()), path = url.pathname;
      const respond = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify(body) });
      if (path.endsWith('/history')) {
        reads.push(path + url.search);
        if (failHistory) { failHistory = false; return respond({}, 503); }
        const type = url.searchParams.get('type'), status = url.searchParams.get('status');
        const items = [failed, completed, profile].filter(item => (!type || item.entryType === type) && (!status || item.status === status));
        return respond({ ...evaluatorHistoryPage(items), projectId, evaluatorCode });
      }
      if (path.includes('/test-runs/')) {
        reads.push(request.method() + ' ' + path);
        expect(request.method()).toBe('GET'); expect(path).toContain('/versions/' + oldVersionId + '/test-runs/');
        const run = path.includes(failedRun.id) ? failedRun : savedRun;
        return respond(path.endsWith('/results') ? diagnosticResults(run) : run);
      }
      if (path.includes('/executions/')) { reads.push(path); return respond({}, 500); }
      return route.fallback();
    });
    const selectTab = async (tab: 'definition' | 'executions') => {
      if (viewport.name === 'mobile') await page.getByRole('combobox', { name: 'Разделы проверки', exact: true }).selectOption(tab);
      else await page.getByRole('tab', { name: tab === 'definition' ? 'Определение' : 'История вызовов', exact: true }).click();
    };
    await page.goto(detailPath + '&catalogQuery=Ясность');
    const editor = page.locator('[data-push-evaluator-instruction-editor="true"] [contenteditable="true"]');
    await expect(editor).toBeVisible(); await editor.click(); await page.keyboard.press('End'); await page.keyboard.type(' История сохраняет мой черновик.');
    await selectTab('executions');
    const history = page.getByRole('region', { name: 'История вызовов проверки', exact: true });
    await expect(history.getByText(/Профиль для регрессии/)).toBeVisible();
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/unified-history'); await mkdir(directory, { recursive: true });
    await history.evaluate(element => element.scrollIntoView({ block: 'start' })); await page.screenshot({ path: resolve(directory, viewport.name + '.png'), fullPage: true });
    await history.getByRole('button', { name: 'Открыть пробный запуск ' + failedRun.id, exact: true }).click();
    const detail = page.getByRole('region', { name: 'Выбранный запуск', exact: true });
    await expect(detail.getByRole('heading', { name: 'Пробный запуск', exact: true })).toBeFocused();
    await detail.evaluate(element => element.scrollIntoView({ block: 'start' })); await page.screenshot({ path: resolve(directory, viewport.name + '-detail.png'), fullPage: true });
    await detail.getByRole('button', { name: 'Строка 1 · Ошибка', exact: true }).click();
    await expect(detail.getByText('Исходные данные недоступны для выполнения проверки.')).toBeVisible();
    await expect(page).toHaveURL(new RegExp('historyVersionId=' + oldVersionId));
    await expect(page).toHaveURL(new RegExp('evaluatorVersionId=' + versionId));
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await selectTab('definition'); await expect(editor).toContainText('История сохраняет мой черновик.');
    await selectTab('executions');
    await history.getByRole('button', { name: 'Открыть пробный запуск ' + savedRun.id, exact: true }).click();
    await detail.getByRole('button', { name: 'Строка 1 · Завершена', exact: true }).click();
    const result = page.getByRole('region', { name: 'Сохранённые результаты пробного запуска' });
    await expect(result.getByText('Основная мысль неясна без дополнительных пояснений.')).toBeVisible();
    await expect(result.getByText('0', { exact: true })).toBeVisible();
    await expect(result.getByText(/Срок хранения источника истёк/)).toBeVisible();
    await expect(page).toHaveURL(new RegExp('historyItemId=' + savedRun.items[0].itemId));
    await result.scrollIntoViewIfNeeded(); await page.screenshot({ path: resolve(directory, viewport.name + '-result.png'), fullPage: true });
    const exactUrl = page.url();
    // Explicitly discard only this authored, unsaved test draft for the reload check.
    page.once('dialog', dialog => dialog.accept()); await page.reload();
    await expect(page).toHaveURL(exactUrl); await expect(result.getByText('0', { exact: true })).toBeVisible();
    await result.getByRole('button', { name: 'Свернуть результат' }).click();
    await expect(detail.getByRole('button', { name: 'Строка 1 · Завершена', exact: true })).toBeFocused();
    await detail.getByRole('button', { name: 'Закрыть выбранный запуск' }).click();
    await expect(history.getByRole('button', { name: 'Открыть пробный запуск ' + savedRun.id, exact: true })).toBeFocused();
    await history.getByLabel('Тип запуска').selectOption('EVALUATOR_TEST'); await history.getByLabel('Состояние запуска').selectOption('FAILED');
    await history.getByRole('button', { name: 'Применить фильтры' }).click();
    await expect(history.getByRole('listitem')).toHaveCount(1); await expect(page).toHaveURL(/executionType=EVALUATOR_TEST/);
    failHistory = true; await history.getByRole('button', { name: 'Обновить историю' }).click();
    await expect(history.getByText('История не загрузилась')).toBeVisible();
    await history.getByRole('button', { name: 'Повторить загрузку истории' }).click();
    await expect(history.getByText('История не загрузилась')).toHaveCount(0);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="История вызовов проверки"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
    const widths = await history.evaluate(element => ({ panel: element.clientWidth, content: element.scrollWidth,
      viewport: window.innerWidth, page: document.documentElement.scrollWidth }));
    expect(widths.content).toBeLessThanOrEqual(widths.panel + 1); expect(widths.page).toBeLessThanOrEqual(widths.viewport + 1);
    expect(reads.some(path => path.includes('/executions/'))).toBe(false); expect(writes).toEqual([]); expect(errors).toEqual([]);
    await page.getByRole('link', { name: 'Каталог проверок', exact: true }).click();
    await expect(page).toHaveURL(/q=/); await page.goBack();
    await expect(page).toHaveURL(/tab=executions/); await expect(history.getByLabel('Тип запуска')).toHaveValue('EVALUATOR_TEST');
    await test.info().attach('unified-history-evidence', { contentType: 'application/json', body: JSON.stringify({ mocked: true, reads, widths, a11y: a11y.violations, errors, writes }) });
  });
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(viewport.name + ' diagnostic save-and-test reuses uncertain request, restores manifest and cancels', async ({ page }) => {
    test.setTimeout(60_000);
    await page.setViewportSize(viewport);
    const { writes } = await install(page);
    const savedId = '22222222-2222-4222-8222-222222222223';
    const commands: { method: string; path: string; body: unknown; key: string | undefined }[] = [];
    let saved = false, firstLaunch = true, run: DiagnosticRun | null = null;
    let savedContent = version(versionId).content;
    const errors: string[] = []; page.on('pageerror', error => errors.push(error.message));
    await page.route('**/api/v1/**', async route => {
      const request = route.request(), path = new URL(request.url()).pathname;
      const respond = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json',
        headers: { 'Cache-Control': 'no-store', ETag: '"push-global-evaluator-E2E_SCREEN_CLARITY-' + (saved ? '3' : '2') + '"' }, body: JSON.stringify(body) });
      if (path === '/api/v1/auth/me') return respond({ user: { ...E2E_AUTH_PROFILE, roles: ['ROLE_ADMIN'],
        permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_PROFILE_EDIT', 'PUSH_QUALITY_PROMPT_EDIT'] } });
      if (path.endsWith('/semantic-budget')) return respond({ ...diagnosticBudget(), projectId });
      if (path === '/api/v1/push-evaluators/' + evaluatorCode + '/versions' && request.method() === 'POST') {
        commands.push({ method: request.method(), path, body: request.postDataJSON(), key: request.headers()['idempotency-key'] });
        saved = true; savedContent = request.postDataJSON().content;
        return respond({ ...version(savedId), ...summary(savedId, 3), current: true, content: savedContent }, 201);
      }
      if (saved && (path.endsWith('/push-evaluators/' + evaluatorCode) || path.endsWith('/push-evaluators/' + evaluatorCode + '/definition'))) {
        return respond({ contractVersion: 'push-global-evaluator-contract-v1', definition: { ...definition, currentVersionId: savedId, definitionRevision: 3 },
          versions: [{ ...summary(savedId, 3), current: true }, { ...summary(versionId, 2), current: false }, summary(oldVersionId, 1)] });
      }
      if (saved && path.endsWith('/versions/' + savedId)) return respond({ ...version(savedId), ...summary(savedId, 3), current: true, content: savedContent });
      if (path.includes('/test-runs')) {
        if (request.method() === 'POST') commands.push({ method: request.method(), path, body: request.postDataJSON(), key: request.headers()['idempotency-key'] });
        if (path.endsWith('/test-runs')) {
          const ids: string[] = request.postDataJSON().itemIds;
          run = { ...diagnosticRun(), projectId, evaluatorCode, evaluatorVersionId: savedId, evaluatorVersion: 3,
            datasetId: mappingDatasetId, datasetRevisionId: mappingRevisionId,
            progress: { total: ids.length, queued: ids.length, running: 0, completed: 0, failed: 0, cancelled: 0 },
            items: ids.map((itemId, index) => ({ ...diagnosticRun().items[0], itemId, executionItemId: diagnosticId(300 + index),
              rowEvaluationId: diagnosticId(400 + index), executionOrdinal: index + 1, frozenOrdinal: index === 0 ? 1 : 26, frozenItemRevision: 3 })) };
          if (firstLaunch) { firstLaunch = false; return respond({ message: 'Synthetic uncertain acknowledgement' }, 502); }
          return respond(run, 201);
        }
        if (path.endsWith('/cancel') && run) {
          run = { ...run, status: 'CANCELLED', revision: 3, completedAt: '2026-09-07T08:00:02Z', updatedAt: '2026-09-07T08:00:02Z',
            progress: { ...run.progress, queued: 0, cancelled: run.progress.total },
            items: run.items.map(item => ({ ...item, status: 'CANCELLED', stateRevision: 3, completedAt: '2026-09-07T08:00:02Z' })) };
        }
        return respond(run);
      }
      return route.fallback();
    });
    await page.goto(detailPath);
    const editor = page.locator('[data-push-evaluator-instruction-editor="true"] [contenteditable="true"]');
    await expect(editor).toBeVisible();
    await editor.click(); await page.keyboard.press('End'); await page.keyboard.type(' Дополнительное правило для синтетической проверки.');
    await page.getByRole('button', { name: 'Пробный запуск', exact: true }).click();
    const panel = page.getByRole('region', { name: 'Пробный запуск проверки' });
    await panel.getByLabel('Набор данных').selectOption(mappingDatasetId);
    await panel.getByLabel('Зафиксированная ревизия').selectOption(mappingRevisionId);
    await panel.getByRole('checkbox', { name: 'Строка 1', exact: true }).check();
    await panel.getByRole('button', { name: 'Следующие строки' }).click();
    await panel.getByRole('checkbox', { name: 'Строка 26', exact: true }).check();
    await expect(panel.getByText('Выбрано 2 из 20')).toBeVisible();
    expect(commands).toEqual([]);
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/diagnostic');
    await mkdir(directory, { recursive: true });
    await panel.getByRole('heading', { name: 'Пробный запуск', exact: true }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: resolve(directory, viewport.name + '.png'), fullPage: false });
    await panel.getByRole('button', { name: 'Сохранить и проверить' }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: resolve(directory, viewport.name + '-selection.png'), fullPage: false });
    await panel.getByRole('button', { name: 'Сохранить и проверить' }).click();
    await expect(panel.getByText(/Ответ запуска не подтверждён/)).toBeVisible();
    expect(commands.filter(command => command.path.endsWith('/versions'))).toHaveLength(1);
    expect(commands.filter(command => command.path.endsWith('/test-runs'))).toHaveLength(1);
    await expect(panel.getByRole('button', { name: 'Изменить параметры', exact: true })).toHaveCount(0);
    await panel.getByRole('button', { name: 'Повторить запрос запуска' }).click();
    await expect(panel.getByRole('heading', { name: 'Запуск версии v3' })).toBeVisible();
    const launches = commands.filter(command => command.path.endsWith('/test-runs'));
    expect(launches).toHaveLength(2); expect(launches[1]).toEqual(launches[0]);
    expect(launches[0].path).toContain('/versions/' + savedId + '/test-runs');
    expect(launches[0].body).toEqual({ datasetId: mappingDatasetId, datasetRevisionId: mappingRevisionId,
      itemIds: [mappingRow(1).itemId, mappingRow(26).itemId], referenceVersions: {}, referenceEntries: {} });
    await expect(page).toHaveURL(new RegExp('testRunId=' + diagnosticRun().id));
    await panel.getByRole('button', { name: 'Свернуть пробный запуск' }).click();
    await expect(page.getByRole('button', { name: 'Пробный запуск', exact: true })).toBeFocused();
    await page.getByRole('button', { name: 'Пробный запуск', exact: true }).click();
    await expect(panel.getByRole('heading', { name: 'Запуск версии v3' })).toBeVisible();
    expect(commands.filter(command => command.path.endsWith('/versions'))).toHaveLength(1);
    await panel.getByRole('button', { name: 'Отменить запуск' }).click();
    await expect(panel.getByText('Отменён', { exact: true })).toBeVisible();
    await expect(panel.getByText('Строка 26', { exact: true })).toBeVisible();
    await panel.getByText('Идентификаторы и происхождение', { exact: true }).click();
    await panel.getByRole('heading', { name: 'Запуск версии v3' }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: resolve(directory, viewport.name + '-status.png'), fullPage: false });
    const widths = await panel.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
      pageWidth: document.documentElement.clientWidth, pageScroll: document.documentElement.scrollWidth }));
    expect(widths.scroll).toBeLessThanOrEqual(widths.width + 1); expect(widths.pageScroll).toBeLessThanOrEqual(widths.pageWidth + 1);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="Пробный запуск проверки"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(value => ['critical', 'serious'].includes(value.impact ?? ''))).toEqual([]);
    expect(errors).toEqual([]); expect(writes).toEqual([]);
    await test.info().attach('diagnostic-ui-evidence', { contentType: 'application/json',
      body: JSON.stringify({ mocked: true, commands, widths, a11y: a11y.violations, errors }) });
  });
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 900 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(viewport.name + ' diagnostic saved results survive expired source and preserve exact row deep links', async ({ page }) => {
    await page.setViewportSize(viewport);
    const { writes } = await install(page);
    const errors: string[] = []; page.on('pageerror', error => errors.push(error.message));
    const first = diagnosticRun('COMPLETED').items[0];
    const second = { ...diagnosticRun('FAILED').items[0], itemId: diagnosticId(102), executionItemId: diagnosticId(8), rowEvaluationId: diagnosticId(9),
      executionOrdinal: 2, frozenOrdinal: 26, failureCode: 'TEST_MODEL_UNAVAILABLE' };
    const third = { ...first, itemId: diagnosticId(103), executionItemId: diagnosticId(10), rowEvaluationId: diagnosticId(11),
      executionOrdinal: 3, frozenOrdinal: 27 };
    const run: DiagnosticRun = { ...diagnosticRun('COMPLETED'), projectId, evaluatorCode, evaluatorVersionId: versionId,
      status: 'PARTIAL', items: [first, second, third], progress: { total: 3, queued: 0, running: 0, completed: 2, failed: 1, cancelled: 0 } };
    const saved = diagnosticResults(run); let resultReads = 0, failNext = false;
    saved.items[2].result = diagnosticResultEnvelope(run, false);
    const requests: string[] = [];
    await page.route('**/api/v1/**', async route => {
      const request = route.request(), path = new URL(request.url()).pathname;
      const respond = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify(body) });
      if (path === '/api/v1/auth/me') return respond({ user: { ...E2E_AUTH_PROFILE, roles: [], permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ'] } });
      if (path.endsWith('/semantic-budget')) return respond({ ...diagnosticBudget(), projectId });
      if (path.includes('/test-runs/')) {
        requests.push(request.method() + ' ' + path);
        if (path.endsWith('/results')) { resultReads++; if (failNext) { failNext = false; return respond({}, 503); } return respond(saved); }
        return respond(run);
      }
      return route.fallback();
    });
    await page.goto(detailPath + '&panel=test-run&testRunId=' + run.id);
    const panel = page.getByRole('region', { name: 'Пробный запуск проверки' });
    const trigger = panel.getByRole('button', { name: 'Результат строки 1', exact: true });
    await expect(trigger).toBeVisible(); expect(resultReads).toBe(0);
    await trigger.click();
    const inspector = page.getByRole('region', { name: 'Сохранённые результаты пробного запуска' });
    await expect(inspector.getByText('Основная мысль неясна без дополнительных пояснений.')).toBeVisible();
    await expect(inspector.getByText('0', { exact: true })).toBeVisible();
    await expect(inspector.getByText('Итог проверки', { exact: true })).toHaveCount(0);
    await expect(inspector.getByText(/Не сохранён|Не сохранена/)).toHaveCount(0);
    await expect(inspector.getByText(/Срок хранения источника истёк/)).toBeVisible();
    await expect(page).toHaveURL(new RegExp('testItemId=' + first.itemId));
    await inspector.getByRole('button', { name: 'Свернуть результат' }).click(); await expect(trigger).toBeFocused();
    await trigger.click();
    const selector = inspector.getByLabel('Строка результата');
    await selector.focus();
    for (const [key, itemId] of [['ArrowDown', second.itemId], ['ArrowDown', third.itemId], ['ArrowUp', second.itemId], ['ArrowUp', first.itemId]]) {
      await page.keyboard.press(key);
      await expect(selector).toHaveValue(itemId); await expect(selector).toBeFocused();
      await expect(page).toHaveURL(new RegExp('testItemId=' + itemId));
      if (itemId === third.itemId) {
        await expect(inspector.getByText('Неприменимо', { exact: true })).toBeVisible();
        await expect(inspector.getByText('Не вызывалась', { exact: true })).toBeVisible();
        await expect(inspector.getByText('Не рассчитывается для неприменимой строки', { exact: true })).toBeVisible();
        await expect(inspector.getByText('0', { exact: true })).toHaveCount(0);
        await expect(inspector.getByText(/не сохран/i)).toHaveCount(0);
      }
    }
    await inspector.getByRole('button', { name: 'Свернуть результат' }).click(); await expect(trigger).toBeFocused();
    await trigger.click();
    await expect(page).toHaveURL(new RegExp('testItemId=' + first.itemId));
    await expect(inspector.getByText('То самое предложение')).toBeVisible();
    await page.reload();
    await expect(inspector.getByText('То самое предложение')).toBeVisible();
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/saved-results'); await mkdir(directory, { recursive: true });
    await inspector.getByRole('heading', { name: 'Сохранённый результат' }).evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '.png'), fullPage: false });
    const measure = () => inspector.evaluate(element => ({ width: element.clientWidth, scroll: element.scrollWidth,
      pageWidth: document.documentElement.clientWidth, pageScroll: document.documentElement.scrollWidth }));
    const savedWidths = await measure();
    const savedA11y = await new AxeBuilder({ page }).include('[aria-label="Сохранённые результаты пробного запуска"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    await selector.focus(); await page.keyboard.press('ArrowDown');
    await expect(selector).toHaveValue(second.itemId); await expect(selector).toBeFocused();
    await expect(inspector.getByText('Модель была недоступна при выполнении проверки.')).toBeVisible();
    await expect(inspector.getByText('Оценка', { exact: true })).toHaveCount(0);
    await expect(page).toHaveURL(new RegExp('testItemId=' + second.itemId));
    await inspector.getByRole('heading', { name: 'Сохранённый результат' }).evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, viewport.name + '-failed.png'), fullPage: false });
    const failedWidths = await measure();
    const failedA11y = await new AxeBuilder({ page }).include('[aria-label="Сохранённые результаты пробного запуска"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    failNext = true; await inspector.getByRole('button', { name: 'Обновить результат', exact: true }).click();
    await expect(inspector.getByText('Сохранённый результат недоступен', { exact: true })).toBeVisible();
    await inspector.getByRole('button', { name: 'Повторить загрузку результата' }).click();
    await expect(inspector.getByText('Модель была недоступна при выполнении проверки.')).toBeVisible();
    for (const widths of [savedWidths, failedWidths]) {
      expect(widths.scroll).toBeLessThanOrEqual(widths.width + 1); expect(widths.pageScroll).toBeLessThanOrEqual(widths.pageWidth + 1);
    }
    for (const a11y of [savedA11y, failedA11y]) expect(a11y.violations.filter(value => ['critical', 'serious'].includes(value.impact ?? ''))).toEqual([]);
    expect(errors).toEqual([]); expect(writes).toEqual([]); expect(requests.every(request => request.startsWith('GET '))).toBe(true);
    await test.info().attach('saved-result-evidence', { contentType: 'application/json', body: JSON.stringify({ mocked: true, requests,
      numericZero: true, notApplicableWithoutScore: true, nativeKeyboardSelection: ['ArrowDown', 'ArrowDown', 'ArrowUp', 'ArrowUp'],
      collapseFocusRestored: true, savedWidths, failedWidths, a11y: { saved: savedA11y.violations, failed: failedA11y.violations }, errors }) });
  });
}

// Isolated, authored fixtures: these checks never call a live provider or write production data.
const projectId = '11111111-1111-4111-8111-111111111111';
const evaluatorCode = 'E2E_SCREEN_CLARITY';
const versionId = '22222222-2222-4222-8222-222222222222';
const oldVersionId = '22222222-2222-4222-8222-222222222221';
const catalogPath = `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`;
const detailPath = `/ai-agent-testing/push-quality/evaluators/${evaluatorCode}?projectId=${projectId}&tab=definition&evaluatorVersionId=${versionId}`;
const definition = {
  evaluatorCode, familyCode: 'CONTENT', label: 'Ясность сообщения',
  description: 'Тестовая проверка: основная мысль понятна без дополнительных объяснений.',
  lifecycleState: 'ACTIVE', definitionRevision: 2, currentVersionId: versionId,
  productionVersionId: oldVersionId, updatedAt: '2026-09-06T09:00:00Z',
};
const usage = {
  projectId, evaluatorCode, policyVersion: 'synthetic-policy-v1',
  summary: { available: true, publishedProfileCount: 2, activeDraftCount: 1, defaultProfileCount: 1,
    historicalPublishedProfileCount: 0, resolutionMode: 'EXPLICIT', reasonCode: 'AVAILABLE' },
  rows: [
    { kind: 'PUBLISHED', profileFamilyId: '33333333-3333-4333-8333-333333333333',
      profileId: '44444444-4444-4444-8444-444444444444', draftId: null, version: 17,
      profileName: 'Тестовый профиль · промо-коммуникации', defaultProfile: true, resolutionMode: 'EXPLICIT',
      href: `/ai-agent-testing/push-quality/profiles/33333333-3333-4333-8333-333333333333?projectId=${projectId}&version=17`,
      declaredEvaluatorVersionId: versionId, evaluatorVersionId: versionId, evaluatorVersion: 2,
      bindingMode: 'PINNED', resolutionSource: 'PUBLICATION_SNAPSHOT', resolutionReasonCode: 'AVAILABLE',
      draftRevision: null, profileFingerprint: 'a'.repeat(64), definitionDigest: 'b'.repeat(64), promptDigest: 'c'.repeat(64) },
    { kind: 'PUBLISHED', profileFamilyId: '33333333-3333-4333-8333-333333333332',
      profileId: '44444444-4444-4444-8444-444444444443', draftId: null, version: 3,
      profileName: 'Тестовый профиль · прежняя версия', defaultProfile: false, resolutionMode: 'EXPLICIT',
      href: `/ai-agent-testing/push-quality/profiles/33333333-3333-4333-8333-333333333332?projectId=${projectId}&version=3`,
      declaredEvaluatorVersionId: oldVersionId, evaluatorVersionId: oldVersionId, evaluatorVersion: 1,
      bindingMode: 'PINNED', resolutionSource: 'PUBLICATION_SNAPSHOT', resolutionReasonCode: 'AVAILABLE',
      draftRevision: null, profileFingerprint: 'd'.repeat(64), definitionDigest: 'e'.repeat(64), promptDigest: 'f'.repeat(64) },
    { kind: 'ACTIVE_DRAFT', profileFamilyId: '33333333-3333-4333-8333-333333333333', profileId: null,
      draftId: '55555555-5555-4555-8555-555555555555', version: null,
      profileName: 'Тестовый черновик · привязка не разрешена', defaultProfile: false, resolutionMode: 'EXPLICIT',
      href: `/ai-agent-testing/push-quality/profiles/33333333-3333-4333-8333-333333333333?projectId=${projectId}&draftId=55555555-5555-4555-8555-555555555555`,
      declaredEvaluatorVersionId: null, evaluatorVersionId: null, evaluatorVersion: null,
      bindingMode: 'UNRESOLVED', resolutionSource: 'UNAVAILABLE', resolutionReasonCode: 'EVALUATOR_VERSION_UNAVAILABLE',
      draftRevision: 9, profileFingerprint: null, definitionDigest: null, promptDigest: null },
  ],
};
const summary = (id: string, version: number) => ({
  versionId: id, version, baseVersionId: version === 2 ? oldVersionId : null,
  contentDigest: String(version).repeat(64), promptDigest: 'b'.repeat(64),
  current: version === 2, production: version === 1, createdBy: 'Тестовый автор', createdAt: '2026-09-06T09:00:00Z',
});
const version = (id: string) => ({
  contractVersion: 'push-global-evaluator-contract-v1', ...definition,
  ...summary(id, id === versionId ? 2 : 1),
  content: {
    contentVersion: 'push-evaluator-template-content-v3', objective: 'Оценить ясность сообщения.',
    applicability: [], violationCriteria: [], compliantCriteria: [], exclusions: [], exceptions: [], requiredContext: [],
    missingContextOutcome: 'NO_CONTEXT_REQUIRED', examples: [], sourceTrace: null,
    rendererConfiguration: {
      configurationVersion: 'push-evaluator-template-renderer-configuration-v3',
      additionalInstructions: '# Ясность сообщения\n\nОцените, насколько понятна основная мысль сообщения.\n\n- Используйте только заголовок и описание.\n- Не додумывайте отсутствующие факты.\n- Верните score от 0 до 1 и короткое объяснение.',
      promptTemplate: '{{additionalInstructions}}', listItemTemplate: '{{item}}', emptyListText: '',
      exampleTemplate: '{{title}}', contextEntryTemplate: '{{key}}={{value}}', evidenceTemplate: '{{field}}={{exactExcerpt}}',
      missingContextDecisions: { noContextRequired: '', notApplicable: '', review: '', reviewFactCheck: '', deferred: '' },
      anchorTemplate: '{{value}} {{label}}',
    },
    numericRubric: {
      rubricVersion: 'push-evaluator-numeric-rubric-v1', judgeRole: 'Редактор', metricDefinition: 'Ясность основной мысли',
      allowedInputs: ['title', 'description'], procedure: ['Прочитайте сообщение.'], highScoreCriteria: ['Мысль понятна.'],
      lowScoreCriteria: ['Мысль неясна.'], reasonPolicy: 'Одно предложение.', evidencePolicy: 'Точная цитата.',
    },
  },
  compiledPrompt: id === versionId ? 'Оцените ясность. Не додумывайте факты.' : 'Оцените ясность.',
  modelConfiguration: { temperature: 0, maxOutputTokens: 512 },
  runtimeConfiguration: {
    configurationVersion: 'push-configurable-evaluator-runtime-v2', mechanism: 'LLM',
    inputs: [{ name: 'title', source: 'TITLE', required: true }, { name: 'description', source: 'DESCRIPTION', required: true }],
    output: { schemaVersion: 'configurable-evaluator-score-v2', evidenceRequired: true,
      scoreScale: { scaleVersion: 'push-evaluator-score-scale-v2', direction: 'HIGHER_IS_BETTER', mode: 'CONTINUOUS', allowedValues: [], anchors: [] } },
    failureAction: 'MARK_FAILED',
  }, lintIssues: [],
});

const executionContract = () => ({
  contractVersion: 'push-evaluator-execution-contract-v1', kind: 'CURRENT_DEPENDENCY_PREVIEW', status: 'RESOLVED',
  projectId, evaluatorCode, evaluatorVersionId: versionId, evaluatorVersion: 2,
  context: { source: 'EVALUATOR_PUBLICATION', profileId: usage.rows[0].profileId,
    profileFamilyId: usage.rows[0].profileFamilyId, profileVersion: 17, profileFingerprint: 'a'.repeat(64),
    publicationId: '77777777-7777-4777-8777-777777777777', snapshotId: null, publicationVersion: 'synthetic-publication-v1',
    executionPlanDigest: 'b'.repeat(64), frozenBindingDigest: 'c'.repeat(64), unavailableReason: null },
  saved: { contentDigest: 'd'.repeat(64), promptDigest: 'e'.repeat(64),
    configuredModelBinding: { mode: 'PROJECT_DEFAULT', modelRef: null, bindingVersion: 'model-binding-v1' },
    modelConfiguration: version(versionId).modelConfiguration, runtimeConfiguration: version(versionId).runtimeConfiguration },
  effectiveRuntimeConfiguration: version(versionId).runtimeConfiguration,
  resolvedInference: { manifestVersion: 'synthetic-inference-v1', runtimePolicyVersion: 'synthetic-runtime-policy-v1',
    taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', provider: 'OLLAMA', modelName: 'gpt-oss:20b', modelSource: 'PINNED_RUNTIME_POLICY',
    projectDefaultModelRevision: null, projectDefaultModelRevisionStatus: 'NOT_USED_BY_PINNED_RUNTIME', maxOutputTokens: 512,
    options: { temperature: 0, seed: 42, numContextTokens: 131072, topP: 1, topK: 40, minP: 0, repeatPenalty: 1, reasoningLevel: 'LOW' },
    providerTimeoutPolicyMillis: 90000, structuredOutputMode: 'JSON_SCHEMA', toolsEnabled: false, streamEnabled: false, manifestDigest: 'f'.repeat(64) },
  currentTransport: { configurationVersion: 'synthetic-transport-v1', responseTimeoutMillis: 180000, connectTimeoutMillis: 10000, maxResponseBytes: 262144 },
  modelObservation: { state: 'AVAILABLE', capabilityProfileVersion: 'synthetic-model-v1', runtimeFingerprint: '1'.repeat(64), reasonCodes: [] },
  references: [{ type: 'BRAND_DICTIONARY', versionId: '66666666-6666-4666-8666-666666666666', selectedEntryIds: [],
    state: 'AVAILABLE', contentDigest: '2'.repeat(64), sourceEntryCount: 40, selectedEntryCount: 40, reasonCode: 'AVAILABLE' }],
  runtimeContracts: { inputResolutionVersion: 'synthetic-input-resolution-v1' },
  dependenciesFingerprintVersion: 'push-evaluator-configuration-dependencies-v1', dependenciesFingerprint: '3'.repeat(64),
  blockers: [], observedAt: '2026-09-06T12:00:00Z', providerCallMade: false, readinessEvidenceCreated: false,
});

const mappingDatasetId = '88888888-8888-4888-8888-888888888888';
const mappingRevisionId = '99999999-9999-4999-8999-999999999999';
const mappingRow = (ordinal: number) => ({ itemId: `aaaaaaaa-aaaa-4aaa-8aaa-${String(ordinal).padStart(12, '0')}`, ordinal, itemRevision: 3 });
const mappingDataset = { datasetId: mappingDatasetId, revisionId: mappingRevisionId, revisionNumber: 7, purpose: 'REGRESSION' };
const mappingResult = () => ({
  schemaVersion: 'push-evaluator-input-mapping-preview-v1', projectId, evaluatorCode, evaluatorVersionId: versionId, evaluatorVersion: 2,
  context: { profileId: usage.rows[0].profileId, profileFamilyId: usage.rows[0].profileFamilyId, profileVersion: 17,
    profileFingerprint: 'a'.repeat(64), publicationId: '77777777-7777-4777-8777-777777777777', executionPlanDigest: 'b'.repeat(64), evaluatorDefinitionDigest: 'c'.repeat(64) },
  dataset: mappingDataset, inputResolutionVersion: 'synthetic-input-resolution-v1', sourceMaterializationVersion: 'synthetic-source-materialization-v1',
  maxValueCodePoints: 2048, observedAt: '2026-09-06T19:00:00Z', providerCallMade: false, readinessEvidenceCreated: false,
  rows: [
    { ...mappingRow(1), sourceState: 'READY', sourceReasonCode: null, inputInvocationState: 'CALLABLE', applicability: 'APPLICABLE',
      inputs: [
        { name: 'title', source: 'TITLE', required: true, sourceState: 'VALUE', sourceStateReason: 'SOURCE_VALUE', resolutionState: 'RESOLVED', reason: 'RESOLVED',
          valueVisibility: 'AVAILABLE', valuePreview: 'Тестовая подстановка: заказ уже в пути', reference: null },
        { name: 'description', source: 'DESCRIPTION', required: true, sourceState: 'VALUE', sourceStateReason: 'SOURCE_VALUE', resolutionState: 'RESOLVED', reason: 'RESOLVED',
          valueVisibility: 'AVAILABLE', valuePreview: 'Курьер доставит заказ сегодня.\nОтследите доставку в приложении — время и адрес доступны в карточке заказа.', reference: null },
        { name: 'insight', source: 'INSIGHT_TITLE', required: false, sourceState: 'MISSING', sourceStateReason: 'SOURCE_FIELD_MISSING', resolutionState: 'OMITTED_OPTIONAL', reason: 'OPTIONAL_SOURCE_MISSING',
          valueVisibility: 'OMITTED', valuePreview: null, reference: null },
      ], conditions: [{ inputName: 'title', operator: 'PRESENT', matched: true }] },
    { ...mappingRow(26), sourceState: 'UNAVAILABLE', sourceReasonCode: 'SOURCE_ITEM_UNAVAILABLE', inputInvocationState: 'NOT_EVALUATED', applicability: null, inputs: [], conditions: [] },
  ],
});

const llmSettingsVersion = 'push-evaluator-llm-settings-v1';
type LlmSettingsValues = { provider: 'OLLAMA'; modelName: string; temperature: number };
type LlmSettingsRevision = {
  revision: number;
  active: boolean;
  values: LlmSettingsValues | null;
  changedAt: string;
};
const llmModels = {
  schemaVersion: llmSettingsVersion,
  projectId,
  minimumTemperature: 0,
  maximumTemperature: 2,
  maximumFractionDigits: 4,
  models: [
    { provider: 'OLLAMA', modelName: 'gpt-oss:20b', digest: '4'.repeat(64), family: 'gpt-oss', parameterSize: '20B', quantization: 'Q4' },
    { provider: 'OLLAMA', modelName: 'qwen3:14b', digest: '5'.repeat(64), family: 'qwen3', parameterSize: '14B', quantization: 'Q4' },
  ],
};

const install = async (page: Page, reader = false) => {
  const writes: string[] = [];
  const requests: string[] = [];
  const settingsBase = `/api/v1/projects/${projectId}/push-quality/llm-settings`;
  const evaluatorSettingsPath = `${settingsBase}/evaluators/${evaluatorCode}`;
  let projectRevision = 2;
  let evaluatorRevision = 0;
  let projectValues: LlmSettingsValues = { provider: 'OLLAMA', modelName: 'gpt-oss:20b', temperature: 0.2 };
  let evaluatorOverride: LlmSettingsRevision | null = null;
  const changedAt = '2026-09-11T06:37:29Z';
  const projectSettings = () => ({
    schemaVersion: llmSettingsVersion,
    projectId,
    expectedRevision: projectRevision,
    configured: { revision: projectRevision, active: true, values: projectValues, changedAt },
    effective: projectValues,
    source: 'PROJECT_DEFAULT',
  });
  const evaluatorSettings = () => {
    const overridden = evaluatorOverride?.active === true && evaluatorOverride.values !== null;
    return {
      schemaVersion: llmSettingsVersion,
      projectId,
      evaluatorCode,
      expectedRevision: evaluatorRevision,
      override: evaluatorOverride,
      resolved: {
        settingsVersion: llmSettingsVersion,
        projectId,
        evaluatorCode,
        source: overridden ? 'EVALUATOR_OVERRIDE' : 'PROJECT_DEFAULT',
        projectRevision,
        evaluatorRevision,
        values: overridden ? evaluatorOverride!.values : projectValues,
        fingerprint: (overridden ? '7' : '6').repeat(64),
      },
    };
  };
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const requestUrl = new URL(request.url());
    const { pathname } = requestUrl;
    requests.push(pathname);
    if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method())) writes.push(`${request.method()} ${pathname}`);
    let body: unknown = [];
    if (pathname === '/api/v1/auth/me') body = { user: { ...E2E_AUTH_PROFILE,
      roles: reader ? ['ROLE_USER'] : ['ROLE_ADMIN'],
      permissions: ['PLATFORM_USE', 'PUSH_QUALITY_PROFILE_READ', 'PUSH_QUALITY_ANNOTATE',
        ...(reader ? [] : ['PUSH_QUALITY_PROMPT_EDIT', 'PUSH_QUALITY_PROFILE_EDIT'])],
    } };
    else if (pathname === '/api/v1/push-quality/projects') body = [{ id: projectId, name: 'Изолированный UI-тест' }];
    else if (pathname === `${settingsBase}/models`) body = llmModels;
    else if (pathname === settingsBase) {
      if (request.method() === 'PUT') {
        const payload = request.postDataJSON() as { expectedRevision: number; modelName: string; temperature: number };
        if (payload.expectedRevision !== projectRevision) return route.fulfill({ status: 409, contentType: 'application/json',
          headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify({ code: 'PUSH_LLM_PROJECT_SETTINGS_REVISION_CONFLICT' }) });
        projectRevision += 1;
        projectValues = { provider: 'OLLAMA', modelName: payload.modelName, temperature: payload.temperature };
      }
      body = projectSettings();
    }
    else if (pathname === evaluatorSettingsPath) {
      if (request.method() === 'PUT') {
        const payload = request.postDataJSON() as { expectedRevision: number; modelName: string; temperature: number };
        if (payload.expectedRevision !== evaluatorRevision) return route.fulfill({ status: 409, contentType: 'application/json',
          headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify({ code: 'PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT' }) });
        evaluatorRevision += 1;
        evaluatorOverride = { revision: evaluatorRevision, active: true,
          values: { provider: 'OLLAMA', modelName: payload.modelName, temperature: payload.temperature }, changedAt };
      } else if (request.method() === 'DELETE') {
        const expectedRevision = Number(requestUrl.searchParams.get('expectedRevision'));
        if (expectedRevision !== evaluatorRevision) return route.fulfill({ status: 409, contentType: 'application/json',
          headers: { 'Cache-Control': 'no-store' }, body: JSON.stringify({ code: 'PUSH_LLM_EVALUATOR_SETTINGS_REVISION_CONFLICT' }) });
        evaluatorRevision += 1;
        evaluatorOverride = { revision: evaluatorRevision, active: false, values: null, changedAt };
      }
      body = evaluatorSettings();
    }
    else if (pathname === '/api/v1/push-evaluators' || pathname.endsWith('/push-evaluator-definitions')) body = { contractVersion: 'push-global-evaluator-contract-v1', evaluators: [definition] };
    else if (pathname.endsWith(`/push-evaluators/${evaluatorCode}/usages`)) body = usage;
    else if (pathname.endsWith(`/push-evaluators/${evaluatorCode}`) || pathname.endsWith(`/push-evaluators/${evaluatorCode}/definition`)) body = {
      contractVersion: 'push-global-evaluator-contract-v1', definition, versions: [summary(versionId, 2), summary(oldVersionId, 1)],
    };
    else if (pathname.endsWith('/execution-contract')) body = executionContract();
    else if (pathname.endsWith('/input-mapping-preview')) body = mappingResult();
    else if (pathname.endsWith(`/datasets/${mappingDatasetId}/revisions/${mappingRevisionId}/input-items`)) {
      const cursor = Number(new URL(request.url()).searchParams.get('afterOrdinal'));
      body = { projectId, dataset: mappingDataset, afterOrdinal: cursor, limit: 25, nextAfterOrdinal: cursor === 0 ? 25 : null,
        items: cursor === 0 ? Array.from({ length: 25 }, (_, i) => mappingRow(i + 1)) : [mappingRow(26)] };
    }
    else if (pathname.endsWith(`/datasets/${mappingDatasetId}/revisions`)) body = [{ id: mappingRevisionId, projectId,
      datasetId: mappingDatasetId, revisionNumber: 7, datasetRevision: 12, purpose: 'REGRESSION', itemCount: 26,
      contentSha256: 'e'.repeat(64), createdBy: 'Тестовый автор', createdAt: '2026-09-06T12:00:00Z' }];
    else if (pathname.endsWith('/push-quality/datasets')) body = [{ id: mappingDatasetId, projectId,
      name: 'Доставка · регрессионный набор', description: 'Изолированный синтетический набор для UI-теста',
      purpose: 'REGRESSION', status: 'ACTIVE', revision: 12, itemCount: 26, labeledItemCount: 0,
      createdAt: '2026-09-06T12:00:00Z', updatedAt: '2026-09-06T12:00:00Z' }];
    else if (pathname.includes(`/push-evaluators/${evaluatorCode}/`) && pathname.includes('/versions/')) body = version(pathname.split('/').at(-1)!);
    else if (pathname.endsWith('/review-feedback')) body = { items: [], nextCursor: null };
    else if (pathname.endsWith('/executions')) body = { contractVersion: 'push-evaluator-execution-history-v1', projectId, evaluatorCode, items: [], nextCursor: null, limit: 25 };
    else if (pathname.endsWith('/history')) body = { schemaVersion: 'push-evaluator-history-v1', projectId, evaluatorCode, items: [], nextCursor: null, limit: 25 };
    await route.fulfill({ status: 200, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', ETag: '"push-global-evaluator-E2E_SCREEN_CLARITY-2"' }, body: JSON.stringify(body) });
  });
  return {
    writes,
    requests,
    createConcurrentEvaluatorOverride: () => {
      evaluatorRevision += 1;
      evaluatorOverride = { revision: evaluatorRevision, active: true,
        values: { provider: 'OLLAMA', modelName: 'gpt-oss:20b', temperature: 0.9 }, changedAt };
    },
  };
};

const screenshot = async (page: Page, name: string) => {
  const directory = resolve(process.cwd(), '../../../..', '.impeccable/review');
  await mkdir(directory, { recursive: true });
  await page.screenshot({ path: resolve(directory, `${name}.png`), fullPage: true });
};

for (const viewport of [{ name: 'desktop', width: 1440, height: 1000 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(`${viewport.name} model settings persist, override, inherit and reject a stale revision`, async ({ page }) => {
    test.setTimeout(60_000);
    await page.setViewportSize(viewport);
    const runtime = await install(page);
    const errors: string[] = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto(detailPath);

    const settings = page.getByRole('region', { name: 'Модель и температура', exact: true });
    const effective = settings.locator('[aria-label="Действующие настройки"]');
    await expect(settings.getByRole('heading', { name: 'Модель и температура', exact: true })).toBeVisible();
    await expect(effective.getByText('Настройки проекта', { exact: true })).toBeVisible();
    await expect(settings.getByText('Изменения применяются только к новым запускам.', { exact: false })).toBeVisible();

    await settings.locator('#push-project-llm-model').selectOption('qwen3:14b');
    await settings.locator('#push-project-llm-temperature').fill('0,35');
    const projectWrite = page.waitForRequest(request => request.method() === 'PUT' && new URL(request.url()).pathname.endsWith('/push-quality/llm-settings'));
    await settings.getByRole('button', { name: 'Сохранить для проекта', exact: true }).click();
    expect((await projectWrite).postDataJSON()).toEqual({ expectedRevision: 2, modelName: 'qwen3:14b', temperature: 0.35 });
    await expect(settings.getByText('Общие настройки проекта сохранены.', { exact: false })).toBeVisible();
    await expect(effective.getByText('qwen3:14b', { exact: true })).toBeVisible();
    await expect(effective.getByText('0,35', { exact: true })).toBeVisible();

    await settings.locator('#push-evaluator-llm-model').selectOption('gpt-oss:20b');
    await settings.locator('#push-evaluator-llm-temperature').fill('0');
    const evaluatorWrite = page.waitForRequest(request => request.method() === 'PUT' && new URL(request.url()).pathname.endsWith(`/evaluators/${evaluatorCode}`));
    await settings.getByRole('button', { name: 'Сохранить для проверки', exact: true }).click();
    expect((await evaluatorWrite).postDataJSON()).toEqual({ expectedRevision: 0, modelName: 'gpt-oss:20b', temperature: 0 });
    await expect(effective.getByText('Настройки проверки', { exact: true })).toBeVisible();
    await expect(effective.getByText('0', { exact: true })).toBeVisible();

    await page.reload();
    await expect(settings.locator('#push-evaluator-llm-model')).toHaveValue('gpt-oss:20b');
    await expect(settings.locator('#push-evaluator-llm-temperature')).toHaveValue('0');
    await expect(effective.getByText('Настройки проверки', { exact: true })).toBeVisible();

    const inheritanceWrite = page.waitForRequest(request => request.method() === 'DELETE'
      && new URL(request.url()).pathname.endsWith(`/evaluators/${evaluatorCode}`));
    await settings.getByRole('button', { name: 'Использовать настройки проекта', exact: true }).click();
    const inheritanceRequest = await inheritanceWrite;
    expect(new URL(inheritanceRequest.url()).searchParams.get('expectedRevision')).toBe('1');
    await expect(settings.getByText('Проверка снова использует настройки проекта.', { exact: false })).toBeVisible();
    await expect(effective.getByText('Настройки проекта', { exact: true })).toBeVisible();
    await expect(effective.getByText('qwen3:14b', { exact: true })).toBeVisible();
    await expect(effective.getByText('0,35', { exact: true })).toBeVisible();

    await settings.locator('#push-project-llm-temperature').fill('0,4');
    await settings.getByRole('button', { name: 'Сохранить для проекта', exact: true }).click();
    await expect(effective.getByText('0,4', { exact: true })).toBeVisible();

    await settings.locator('#push-evaluator-llm-temperature').fill('0,55');
    runtime.createConcurrentEvaluatorOverride();
    await settings.getByRole('button', { name: 'Сохранить для проверки', exact: true }).click();
    await expect(settings.getByText('Настройки уже изменены в другой сессии.', { exact: false })).toBeVisible();
    await expect(settings.locator('#push-evaluator-llm-temperature')).toHaveValue('0,55');

    const geometry = await settings.evaluate(element => ({
      width: element.clientWidth,
      scroll: element.scrollWidth,
      pageWidth: document.documentElement.clientWidth,
      pageScroll: document.documentElement.scrollWidth,
      viewportWidth: window.innerWidth,
      mobileMediaMatches: window.matchMedia('(max-width: 600px)').matches,
      buttons: [...element.querySelectorAll('button')].map(button => ({
        label: button.getAttribute('aria-label') ?? button.textContent?.trim() ?? '',
        height: button.getBoundingClientRect().height,
        minHeight: getComputedStyle(button).minHeight,
        parentClass: button.parentElement?.className ?? '',
      })),
    }));
    expect(geometry.scroll).toBeLessThanOrEqual(geometry.width + 1);
    expect(geometry.pageScroll).toBeLessThanOrEqual(geometry.pageWidth + 1);
    if (viewport.name === 'mobile') {
      expect(geometry.mobileMediaMatches, JSON.stringify(geometry)).toBe(true);
      expect(geometry.buttons.filter(button => button.height < 44)).toEqual([]);
    }
    const a11y = await new AxeBuilder({ page }).include('[aria-labelledby="push-evaluator-llm-settings-title"]')
      .withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(value => ['critical', 'serious'].includes(value.impact ?? ''))).toEqual([]);
    expect(runtime.writes).toEqual([
      `PUT /api/v1/projects/${projectId}/push-quality/llm-settings`,
      `PUT /api/v1/projects/${projectId}/push-quality/llm-settings/evaluators/${evaluatorCode}`,
      `DELETE /api/v1/projects/${projectId}/push-quality/llm-settings/evaluators/${evaluatorCode}`,
      `PUT /api/v1/projects/${projectId}/push-quality/llm-settings`,
      `PUT /api/v1/projects/${projectId}/push-quality/llm-settings/evaluators/${evaluatorCode}`,
    ]);
    expect(errors).toEqual([]);
    await test.info().attach('model-temperature-settings-evidence', { contentType: 'application/json', body: JSON.stringify({
      synthetic: true, viewport, projectRevisionPersisted: true, explicitZeroPreserved: true,
      overridePersistedAcrossReload: true, inheritanceTombstone: true, inheritedProjectUpdate: true,
      staleRevisionRejected: true, failedDraftPreserved: true, geometry, axeCriticalSerious: 0,
    }) });
  });
}

for (const viewport of [{ name: 'desktop', width: 1440, height: 1000 }, { name: 'mobile', width: 390, height: 844 }]) {
  test(`${viewport.name} mapping preview selects frozen rows without inference or draft loss`, async ({ page }) => {
    await page.setViewportSize(viewport);
    const { requests, writes } = await install(page);
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review/mapping');
    await mkdir(directory, { recursive: true });
    await page.goto(detailPath);
    const title = page.getByRole('textbox', { name: 'Название', exact: true });
    await expect(title).toHaveValue('Ясность сообщения');
    await title.fill('Черновик остаётся в редакторе');
    await page.getByRole('button', { name: 'Подстановка переменных', exact: true }).click();
    const panel = page.getByRole('region', { name: 'Подстановка переменных проверки' });
    await expect(panel.getByRole('heading', { name: 'Подстановка переменных', exact: true })).toBeFocused();
    await expect(panel.getByRole('option', { name: /Тестовый профиль · промо-коммуникации/ })).toBeAttached();
    await page.screenshot({ path: resolve(directory, `${viewport.name}-initial.png`), fullPage: false });
    expect(requests.filter(path => path.endsWith('/input-items'))).toHaveLength(0);
    const profileSelect = panel.getByLabel('Опубликованный профиль и версия');
    await profileSelect.selectOption(`${usage.rows[0].profileId}:17`);
    await expect.poll(() => new URL(page.url()).searchParams.get('contractProfileId')).toBe(usage.rows[0].profileId);
    await expect(profileSelect).toHaveValue(`${usage.rows[0].profileId}:17`);
    expect(await profileSelect.evaluate((element: HTMLSelectElement) => element.selectedOptions[0].text)).toMatch(/^v17 · /);
    await panel.getByLabel('Набор данных', { exact: true }).selectOption(mappingDatasetId);
    await expect(panel.getByRole('option', { name: 'Ревизия 7 · строк: 26' })).toBeAttached();
    await panel.getByLabel('Зафиксированная ревизия').selectOption(mappingRevisionId);
    await panel.getByRole('checkbox', { name: 'Строка 1', exact: true }).check();
    await panel.getByRole('button', { name: 'Следующие строки' }).click();
    await panel.getByRole('checkbox', { name: 'Строка 26', exact: true }).check();
    await expect(panel.getByText('Выбрано 2 из 10')).toBeVisible();
    expect(writes).toEqual([]);
    await panel.getByRole('heading', { name: 'Подстановка переменных', exact: true }).evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, `${viewport.name}-selection.png`), fullPage: false });
    const post = page.waitForRequest(request => request.method() === 'POST' && request.url().endsWith('/input-mapping-preview'));
    await panel.getByRole('button', { name: 'Показать подстановку', exact: true }).click();
    expect((await post).postDataJSON()).toEqual({ profileId: usage.rows[0].profileId, profileVersion: 17,
      datasetId: mappingDatasetId, datasetRevisionId: mappingRevisionId, itemIds: [mappingRow(1).itemId, mappingRow(26).itemId] });
    await expect(panel.getByText('Тестовая подстановка: заказ уже в пути')).toBeVisible();
    await expect(panel.getByText('Источник недоступен. Значения не подменяются пустой строкой.')).toBeVisible();
    await panel.getByRole('heading', { name: 'Подстановка для 2 строк' }).evaluate(element => element.scrollIntoView({ block: 'start' }));
    await page.screenshot({ path: resolve(directory, `${viewport.name}-result.png`), fullPage: false });
    const geometry = await panel.evaluate(section => ({ width: section.clientWidth, scroll: section.scrollWidth,
      pageWidth: document.documentElement.clientWidth, pageScroll: document.documentElement.scrollWidth,
      buttons: Array.from(section.querySelectorAll('button')).map(button => button.getBoundingClientRect().height) }));
    const valueLayout = await panel.getByText('Курьер доставит заказ сегодня.', { exact: false }).evaluate(element => {
      const style = getComputedStyle(element);
      const cellStyle = getComputedStyle(element.closest('td')!);
      return { whiteSpace: style.whiteSpace, overflow: style.overflow, textOverflow: style.textOverflow,
        cellOverflow: cellStyle.overflow, cellWhiteSpace: cellStyle.whiteSpace };
    });
    expect(valueLayout.whiteSpace).toBe('pre-wrap');
    expect(valueLayout.overflow).not.toBe('hidden');
    expect(valueLayout.cellOverflow).not.toBe('hidden');
    expect(valueLayout.cellWhiteSpace).not.toBe('nowrap');
    expect(geometry.scroll).toBeLessThanOrEqual(geometry.width + 1);
    expect(geometry.pageScroll).toBeLessThanOrEqual(geometry.pageWidth + 1);
    if (viewport.name === 'mobile') expect(geometry.buttons.every(height => height >= 44)).toBe(true);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="Подстановка переменных проверки"]')
      .withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(value => ['critical', 'serious'].includes(value.impact ?? ''))).toEqual([]);
    await panel.getByRole('button', { name: 'Свернуть подстановку' }).click();
    await expect(page.getByRole('button', { name: 'Подстановка переменных', exact: true })).toBeFocused();
    await expect(title).toHaveValue('Черновик остаётся в редакторе');
    await page.getByRole('button', { name: 'Подстановка переменных', exact: true }).click();
    await expect(panel.getByText('Выбрано 0 из 10')).toBeVisible();
    await expect(panel.getByText('Тестовая подстановка: заказ уже в пути')).toHaveCount(0);
    expect(requests.some(path => /\/datasets\/[^/]+\/items$/.test(path))).toBe(false);
    expect(writes).toEqual([`POST /api/v1/projects/${projectId}/push-evaluators/${evaluatorCode}/versions/${versionId}/input-mapping-preview`]);
    await test.info().attach('mapping-preview-ui-evidence', { contentType: 'application/json', body: JSON.stringify({ synthetic: true,
      viewport, geometry, valueLayout, axeCriticalSerious: 0, providerCalls: 0, mutations: 0, readOnlyPreviewPosts: 1, selectedOrdinals: [1, 26], draftPreserved: true }) });
  });

  test(`${viewport.name} execution contract uses exact publication and preserves draft`, async ({ page }) => {
    await page.setViewportSize(viewport);
    const { requests, writes } = await install(page);
    await page.goto(detailPath);
    const title = page.getByRole('textbox', { name: 'Название', exact: true });
    await expect(title).toHaveValue('Ясность сообщения');
    await title.fill('Черновик для проверки контракта');
    await page.getByRole('button', { name: 'Контракт исполнения', exact: true }).click();
    const panel = page.getByRole('region', { name: 'Контракт исполнения проверки' });
    await expect(panel.getByRole('option', { name: /Тестовый профиль · промо-коммуникации/ })).toBeAttached();
    expect(requests.filter(path => path.endsWith('/execution-contract'))).toHaveLength(0);
    await panel.getByLabel('Опубликованный профиль и версия').selectOption(`${usage.rows[0].profileId}:17`);
    await expect(panel.getByText('Зависимости разрешены')).toBeVisible();
    await expect(panel.getByText('Профиль v17 · проверка v2')).toBeVisible();
    await expect(panel.getByText('180 с · фактическое')).toBeVisible();
    await expect(page).toHaveURL(/contractProfileVersion=17/);
    await panel.getByRole('heading', { name: 'Контракт исполнения в проекте' }).scrollIntoViewIfNeeded();
    const directory = resolve(process.cwd(), '../../../..', '.impeccable/review');
    await mkdir(directory, { recursive: true });
    await page.screenshot({ path: resolve(directory, `${viewport.name}-execution-contract.png`), fullPage: false });
    await panel.getByText('Идентификаторы, отпечатки и полные параметры', { exact: true }).click();
    await panel.getByText('Отпечаток конфигурационных зависимостей', { exact: true }).scrollIntoViewIfNeeded();
    await page.screenshot({ path: resolve(directory, `${viewport.name}-execution-contract-details.png`), fullPage: false });
    const widths = await panel.evaluate(section => ({ width: section.clientWidth, scroll: section.scrollWidth,
      pageWidth: document.documentElement.clientWidth, pageScroll: document.documentElement.scrollWidth }));
    expect(widths.scroll).toBeLessThanOrEqual(widths.width + 1);
    expect(widths.pageScroll).toBeLessThanOrEqual(widths.pageWidth + 1);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="Контракт исполнения проверки"]')
      .withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(value => ['critical', 'serious'].includes(value.impact ?? ''))).toEqual([]);
    await panel.getByRole('button', { name: 'Свернуть контракт' }).click();
    await expect(page.getByRole('button', { name: 'Контракт исполнения', exact: true })).toBeFocused();
    await expect(title).toHaveValue('Черновик для проверки контракта');
    await page.getByRole('button', { name: 'Где используется', exact: true }).click();
    await page.getByRole('button', { name: 'Контракт этой публикации' }).click();
    await expect(panel).toBeVisible();
    await expect(panel.getByText('Профиль v17 · проверка v2')).toBeVisible();
    await expect(title).toHaveValue('Черновик для проверки контракта');
    expect(writes).toEqual([]);
    await test.info().attach('execution-contract-ui-evidence', { contentType: 'application/json',
      body: JSON.stringify({ synthetic: true, viewport, widths, axeCriticalSerious: 0, writes, exactProfileVersion: 17, evaluatorVersion: 2 }) });
  });
}

test('catalog peek → exact standalone page preserves drafts and native navigation', async ({ page }) => {
  const { writes } = await install(page);
  await page.goto(catalogPath);
  await page.getByRole('searchbox', { name: 'Поиск проверок' }).fill('Ясность');
  await page.getByRole('link', { name: 'Ясность сообщения', exact: true }).click();
  await expect(page.locator('[data-details-drawer="true"]')).toBeVisible();
  const pageLink = page.getByRole('link', { name: 'Открыть страницу проверки' });
  await expect(pageLink.getByText('Открыть страницу', { exact: true })).toBeVisible();
  await screenshot(page, 'desktop-drawer');
  await expect(pageLink).toHaveAttribute('href', new RegExp(`tab=definition.*evaluatorVersionId=${versionId}`));
  await pageLink.click();
  await expect(page.locator('[data-push-evaluator-standalone]')).toBeVisible();
  const title = page.getByRole('textbox', { name: 'Название', exact: true });
  await expect(title).toHaveValue('Ясность сообщения');
  await screenshot(page, 'desktop');
  await title.fill('Черновик между вкладками');
  await page.getByRole('tab', { name: 'Комментарии', exact: true }).click();
  await page.getByRole('tab', { name: 'Версии', exact: true }).click();
  await page.getByRole('tab', { name: 'Определение', exact: true }).click();
  await expect(title).toHaveValue('Черновик между вкладками');
  await page.getByRole('link', { name: 'Каталог проверок', exact: true }).click();
  await page.getByRole('button', { name: 'Продолжить редактирование', exact: true }).click();
  await expect(title).toHaveValue('Черновик между вкладками');
  await page.getByRole('link', { name: 'Каталог проверок', exact: true }).click();
  await page.getByRole('button', { name: 'Уйти без сохранения', exact: true }).click();
  await expect(page.getByRole('searchbox', { name: 'Поиск проверок' })).toHaveValue('Ясность');
  expect(writes).toEqual([]);
});

test('mobile read-only definition and version diff reflow without overflow', async ({ page }) => {
  const { writes } = await install(page, true);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto(detailPath);
  await expect(page.getByRole('textbox', { name: 'Название', exact: true })).toHaveAttribute('readonly', '');
  await expect(page.getByRole('button', { name: 'Создать версию', exact: true })).toHaveCount(0);
  await screenshot(page, 'mobile');
  await page.getByRole('combobox', { name: 'Разделы проверки', exact: true }).selectOption('versions');
  await expect(page.getByText('Скомпилированная инструкция модели — изменено')).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(1);
  const internalWidths = await page.locator('[aria-label="История версий проверки"]').evaluate(section => {
    const tableScroll = section.querySelector('table')!.parentElement!;
    const root = section.closest('[data-push-evaluator-standalone]')!;
    return {
      rootWidth: root.clientWidth, rootScrollWidth: root.scrollWidth,
      sectionWidth: section.getBoundingClientRect().width,
      tableViewportWidth: tableScroll.clientWidth, tableScrollWidth: tableScroll.scrollWidth,
    };
  });
  expect(internalWidths.rootScrollWidth).toBeLessThanOrEqual(internalWidths.rootWidth + 1);
  expect(internalWidths.sectionWidth).toBeLessThanOrEqual(internalWidths.rootWidth + 1);
  expect(internalWidths.tableViewportWidth).toBeLessThanOrEqual(internalWidths.rootWidth + 1);
  const a11y = await new AxeBuilder({ page }).include('[data-push-evaluator-standalone]').withTags(['wcag2a', 'wcag2aa']).analyze();
  expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
  await screenshot(page, 'mobile-versions');
  expect(writes).toEqual([]);
});

for (const mobile of [false, true]) {
  test(`${mobile ? 'mobile reader' : 'desktop author'} exact usage sheet is scoped, lazy and does not discard draft`, async ({ page }) => {
    const { writes, requests } = await install(page, mobile);
    if (mobile) await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(mobile ? catalogPath : detailPath);
    if (mobile) {
      await page.getByRole('link', { name: 'Ясность сообщения', exact: true }).click();
      await page.getByRole('link', { name: 'Открыть страницу проверки' }).click();
      expect(requests).toContain(`/api/v1/projects/${projectId}/push-evaluator-definitions`);
      expect(requests).not.toContain('/api/v1/push-evaluators');
    }
    await expect(page.getByRole('textbox', { name: 'Название', exact: true })).toBeVisible();
    expect(requests.some(path => path.endsWith('/usages'))).toBe(false);
    if (!mobile) await page.getByRole('textbox', { name: 'Название', exact: true }).fill('Черновик сохранён в форме');
    await page.getByRole('button', { name: 'Где используется', exact: true }).click();
    const sheet = page.getByRole('dialog', { name: 'Где используется проверка', exact: true });
    await expect(sheet.getByRole('listitem')).toHaveCount(3);
    await expect(page).toHaveURL(/panel=usages/);
    await expect(sheet.getByText('v17', { exact: true })).toBeVisible();
    await expect(sheet.getByText(/Подтверждённых привязок: 1. Без точной версии: 1/)).toBeVisible();
    await sheet.getByLabel('Показать привязки', { exact: true }).selectOption('selected');
    await expect(sheet.getByRole('listitem')).toHaveCount(1);
    await sheet.getByText('Идентификаторы и отпечатки', { exact: true }).click();
    const bounds = await sheet.evaluate(element => ({ width: element.clientWidth, scrollWidth: element.scrollWidth, viewport: window.innerWidth }));
    expect(bounds.scrollWidth).toBeLessThanOrEqual(bounds.width + 1);
    expect(bounds.width).toBeLessThanOrEqual(bounds.viewport + 1);
    const a11y = await new AxeBuilder({ page }).include('[aria-label="Где используется проверка"]').withTags(['wcag2a', 'wcag2aa']).analyze();
    expect(a11y.violations.filter(item => ['critical', 'serious'].includes(item.impact ?? ''))).toEqual([]);
    await sheet.locator('[data-details-drawer-body="true"]').evaluate(element => { element.scrollTop = 0; });
    await screenshot(page, mobile ? 'mobile-usages' : 'desktop-usages');
    if (mobile) {
      await sheet.locator('[data-details-drawer-body="true"]').evaluate(element => { element.scrollTop = element.scrollHeight; });
      await screenshot(page, 'mobile-usages-details');
    }
    await page.keyboard.press('Escape');
    await expect(sheet).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Где используется', exact: true })).toBeFocused();
    await expect(page).not.toHaveURL(/panel=usages/);
    if (!mobile) await expect(page.getByRole('textbox', { name: 'Название', exact: true })).toHaveValue('Черновик сохранён в форме');
    expect(writes).toEqual([]);
    expect(requests.some(path => path.includes('/executions'))).toBe(false);
  });
}
