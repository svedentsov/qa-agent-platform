// Technical browser acceptance only. No runner artifacts, payload files or LLM calls.
import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const check = (value, code) => { if (!value) throw new Error(code); };
const text = () => Array.from(randomBytes(24), byte => String.fromCodePoint(0x430 + byte % 32)).join('');
const sha = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');
const itemsHash = items => sha([...items].sort((a, b) => a.id.localeCompare(b.id)));
const msk = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Moscow',
  dateStyle: 'short', timeStyle: 'medium' }).format(new Date()) + ' MSK';

// Browser fetch keeps the current principal and CSRF protection; never bypasses IAM.
const request = (page, path, method = 'GET', body, headers = {}) => page.evaluate(async args => {
  const cookie = document.cookie.split('; ').find(value => value.startsWith('XSRF-TOKEN='));
  const response = await fetch(args.path, { method: args.method, credentials: 'same-origin', cache: 'no-store',
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': cookie ? decodeURIComponent(cookie.slice(11)) : '', ...args.headers },
    ...(args.body === undefined ? {} : { body: JSON.stringify(args.body) }) });
  return { status: response.status, body: response.status === 204 ? null : await response.json() };
}, { path, method, body, headers });

export async function verifyDatasetBoundaries({ browser, context, page, api, route, projectId, onStage }) {
  const proof = { startedAt: msk(), targets: [], membership: null, pageErrors: 0, modelLaunches: 0,
    requests: [], deniedApi: [], cleanup: [], renderedMessages: [], networkMocks: 0, dataFilesCreated: 0 };
  const pendingItems = new Map();
  let readerContext;
  let reader;
  let granted;
  let stage = 'BOUNDARY_START';
  const phase = value => { stage = value; onStage(value); };
  const watch = (target, principal) => {
    target.setDefaultTimeout(30_000);
    target.on('pageerror', () => proof.pageErrors++);
    target.on('request', req => {
      const path = new URL(req.url()).pathname;
      if (!['GET', 'HEAD', 'OPTIONS'].includes(req.method()) && path.startsWith(api)) {
        proof.requests.push({ principal, method: req.method(), path });
        if (/test-runs|golden-pipeline-runs|\/launch/.test(path)) proof.modelLaunches++;
      }
    });
  };
  watch(page, 'ADMIN');
  const responseFor = (target, method, path) => {
    const pending = target.waitForResponse(response => response.request().method() === method
      && new URL(response.url()).pathname === path);
    pending.catch(() => {});
    return pending;
  };
  const mutate = async (target, method, path, status, action) => {
    const pending = responseFor(target, method, path);
    await action();
    const response = await pending;
    check(response.status() === status, 'BOUNDARY_HTTP_STATUS');
    return status === 204 ? null : response.json();
  };
  const edit = async target => {
    await target.getByRole('button', { name: /^Редактировать (пример|значение)$/ }).click();
    return target.getByRole('heading', { name: /^Редактировать (пример|значение)$/ }).locator('xpath=ancestor::form');
  };
  const inspectMessage = async (target, form, message, kind) => {
    const content = form.getByText(message, { exact: true });
    for (const viewport of [{ width: 1440, height: 900 }, { width: 768, height: 1024 }, { width: 390, height: 844 }]) {
      await target.setViewportSize(viewport);
      await content.scrollIntoViewIfNeeded();
      // Capture only this fixed, generic error text in RAM. Never capture the
      // form, surrounding dataset values, browser trace, screenshot file or DOM.
      const metrics = await content.evaluate((element, expected) => {
        const rect = element.getBoundingClientRect();
        const style = getComputedStyle(element);
        return { exactGenericText: element.textContent.trim() === expected,
          containsInput: Boolean(element.querySelector('input, textarea, select')),
          width: rect.width, height: rect.height, left: rect.left, right: rect.right,
          clientWidth: element.clientWidth, scrollWidth: element.scrollWidth,
          fontSize: style.fontSize, color: style.color, liveRole: element.closest('[role]')?.getAttribute('role') ?? null };
      }, message);
      check(metrics.exactGenericText && !metrics.containsInput, 'BOUNDARY_VISUAL_PAYLOAD_SCOPE');
      check(metrics.width > 0 && metrics.height > 0 && metrics.left >= -1 && metrics.right <= viewport.width + 1
        && metrics.scrollWidth <= metrics.clientWidth + 1, 'BOUNDARY_ERROR_MESSAGE_CLIPPED');
      proof.renderedMessages.push({ kind, viewport, ...metrics });
      const screenshot = await content.screenshot({ animations: 'disabled' });
      console.log(JSON.stringify({ status: 'BOUNDARY_GENERIC_MESSAGE_VISUAL', kind, viewport,
        imageBase64: screenshot.toString('base64') }));
    }
    await target.setViewportSize({ width: 1440, height: 900 });
  };
  const loginReader = async (endCurrentSession = false) => {
    if (!reader || endCurrentSession) {
      if (readerContext) await readerContext.close();
      readerContext = await browser.newContext({ baseURL: 'http://localhost:8080', serviceWorkers: 'block',
        viewport: { width: 1440, height: 900 } });
      reader = await readerContext.newPage();
      watch(reader, 'READER');
      const readerCdp = await readerContext.newCDPSession(reader);
      await readerCdp.send('Network.enable');
      await readerCdp.send('Network.setCacheDisabled', { cacheDisabled: true });
    }
    await reader.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality%2Fdatasets');
    await reader.getByLabel('Логин').fill('pcqg-e2e-read-only');
    await reader.getByRole('textbox', { name: 'Пароль' }).fill(readFileSync(fileURLToPath(
      new URL('../../../../../.secrets/push-quality-e2e-read-only-password', import.meta.url)), 'utf8').trim());
    await reader.getByRole('button', { name: 'Войти', exact: true }).click();
    await reader.waitForURL(/\/push-quality\/datasets/);
  };
  try {
    phase('BOUNDARY_READER_LOGIN');
    await loginReader();
    const identity = await request(reader, '/api/v1/auth/me');
    check(identity.status === 200 && identity.body.user.username === 'pcqg-e2e-read-only', 'BOUNDARY_READER_IDENTITY');
    const permissions = identity.body.user.permissions;
    check(permissions.includes('PUSH_QUALITY_PROFILE_READ') && !permissions.includes('PUSH_QUALITY_PROFILE_EDIT')
      && !identity.body.user.roles.includes('ROLE_ADMIN'), 'BOUNDARY_READER_PERMISSIONS');
    const membershipPath = '/api/v1/admin/projects/' + projectId + '/memberships';
    const memberships = await request(page, membershipPath);
    check(memberships.status === 200 && !memberships.body.some(member =>
      member.userId === identity.body.user.userId && member.revokedAt === null), 'BOUNDARY_EXISTING_MEMBERSHIP');
    check((await request(reader, api + '/datasets')).status === 404, 'BOUNDARY_PROJECT_ISOLATION');
    phase('BOUNDARY_TEMPORARY_MEMBERSHIP');
    const grant = await request(page, membershipPath + '/' + identity.body.user.userId, 'PUT',
      { reason: 'Temporary dataset UI permission acceptance; restore by revoking this exact membership.' });
    check(grant.status === 200 && grant.body.changed === true, 'BOUNDARY_GRANT_FAILED');
    granted = grant.body.membership;
    proof.membership = { id: granted.id, userId: granted.userId, projectId, revision: granted.revision, restored: false };
    console.log(JSON.stringify({ status: 'BOUNDARY_MEMBERSHIP_CREATED', ...proof.membership, checkedAt: msk() }));
    // Project IDs are loaded into the principal at login. A grant does not
    // silently elevate the older session; build a fresh authenticated context.
    await loginReader(true);
    check((await request(reader, api + '/datasets')).status === 200, 'BOUNDARY_READER_PROJECT_READ');

    for (const target of [
      { id: '7ddeffd4-e5a8-4ec5-80c3-e51c8db97465', golden: true },
      { id: '33438db3-7206-471f-9d3a-49811eb6f16a', golden: false },
    ]) {
      phase('BOUNDARY_CREATE');
      const noun = target.golden ? 'значение' : 'пример';
      const base = api + '/datasets/' + target.id;
      const requestStart = proof.requests.length;
      const before = await request(page, base + '/items');
      check(before.status === 200, 'BOUNDARY_BEFORE_READ');
      await page.goto(route + '/' + target.id + '?projectId=' + projectId + '&tab=items');
      await page.getByRole('button', { name: 'Добавить ' + noun, exact: true }).click();
      const form = page.getByRole('heading', { name: 'Добавить ' + noun, exact: true }).locator('xpath=ancestor::form');
      await form.getByRole('textbox', { name: 'Заголовок push-сообщения' }).fill(text());
      await form.getByRole('textbox', { name: 'Текст push-сообщения' }).fill(text());
      const created = await mutate(page, 'POST', base + '/items:idempotent', 201,
        () => form.getByRole('button', { name: 'Добавить ' + noun, exact: true }).click());
      const itemPath = base + '/items/' + created.id;
      pendingItems.set(itemPath, created.id);
      const itemUrl = route + '/' + target.id + '/items/' + created.id + '?projectId=' + projectId;
      await page.waitForURL(url => url.pathname.endsWith('/items/' + created.id));
      const winnerForm = await edit(page);
      const stale = await context.newPage();
      watch(stale, 'STALE_ADMIN');
      const staleCdp = await context.newCDPSession(stale);
      await staleCdp.send('Network.enable');
      await staleCdp.send('Network.setCacheDisabled', { cacheDisabled: true });
      try {
        phase('BOUNDARY_CONFLICT');
        await stale.goto(itemUrl);
        const staleForm = await edit(stale);
        const winnerBody = text();
        const staleBody = text();
        await winnerForm.getByRole('textbox', { name: 'Текст push-сообщения' }).fill(winnerBody);
        await staleForm.getByRole('textbox', { name: 'Текст push-сообщения' }).fill(staleBody);
        const winner = await mutate(page, 'PATCH', itemPath, 200,
          () => winnerForm.getByRole('button', { name: 'Сохранить изменения', exact: true }).click());
        check(winner.revision === created.revision + 1, 'BOUNDARY_WINNER_REVISION');
        await mutate(stale, 'PATCH', itemPath, 412,
          () => staleForm.getByRole('button', { name: 'Сохранить изменения', exact: true }).click());
        await staleForm.getByText('Датасет изменился в другой сессии. Обновите страницу и повторите действие.', { exact: true }).waitFor();
        check(await staleForm.getByRole('textbox', { name: 'Текст push-сообщения' }).inputValue() === staleBody,
          'BOUNDARY_UNSAVED_EDIT_LOST');
        if (target.golden) await inspectMessage(stale, staleForm,
          'Датасет изменился в другой сессии. Обновите страницу и повторите действие.', 'CONFLICT');
        const stored = await request(page, itemPath);
        check(stored.status === 200 && stored.body.revision === winner.revision
          && stored.body.input.body === winnerBody, 'BOUNDARY_WINNER_OVERWRITTEN');
        await stale.reload();
        await stale.getByText(winnerBody, { exact: true }).waitFor();

        phase('BOUNDARY_READ_ONLY_UI');
        await reader.goto(itemUrl);
        await reader.getByText(winnerBody, { exact: true }).waitFor();
        const readerForm = await edit(reader);
        const deniedBody = text();
        await readerForm.getByRole('textbox', { name: 'Текст push-сообщения' }).fill(deniedBody);
        await mutate(reader, 'PATCH', itemPath, 403,
          () => readerForm.getByRole('button', { name: 'Сохранить изменения', exact: true }).click());
        await readerForm.getByText('Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.', { exact: true }).waitFor();
        check(await readerForm.getByRole('textbox', { name: 'Текст push-сообщения' }).inputValue() === deniedBody,
          'BOUNDARY_DENIED_EDIT_LOST');
        if (target.golden) await inspectMessage(reader, readerForm,
          'Недостаточно прав для изменения датасета. Обновите сессию или обратитесь к администратору.', 'PERMISSION');
        for (const [method, path, body, headers] of [
          ['POST', base + '/items:idempotent', { name: text(), input: winner.input, oracle: winner.oracle,
            labelStatus: winner.labelStatus }, { 'Idempotency-Key': randomUUID() }],
          ['DELETE', itemPath, undefined, { 'If-Match': '"push-dataset-item-' + winner.revision + '"' }],
        ]) {
          const denied = await request(reader, path, method, body, headers);
          check(denied.status === 403, 'BOUNDARY_MUTATION_PERMISSION_BYPASS');
          proof.deniedApi.push({ method, path, status: denied.status });
        }
        const afterDenied = await request(page, itemPath);
        check(afterDenied.status === 200 && sha(afterDenied.body) === sha(winner), 'BOUNDARY_DENIED_WRITE_PERSISTED');
        phase('BOUNDARY_ARCHIVE');
        await page.goto(itemUrl);
        await page.getByRole('button', { name: 'Удалить ' + noun, exact: true }).click();
        await mutate(page, 'DELETE', itemPath, 204,
          () => page.getByRole('alertdialog').getByRole('button', { name: 'Удалить', exact: true }).click());
        pendingItems.delete(itemPath);
        const after = await request(page, base + '/items');
        check(after.status === 200 && itemsHash(before.body) === itemsHash(after.body), 'BOUNDARY_EXISTING_VALUES_CHANGED');
        const expectedRequests = [ ['ADMIN', 'POST', base + '/items:idempotent'], ['ADMIN', 'PATCH', itemPath],
          ['STALE_ADMIN', 'PATCH', itemPath], ['READER', 'PATCH', itemPath],
          ['READER', 'POST', base + '/items:idempotent'], ['READER', 'DELETE', itemPath], ['ADMIN', 'DELETE', itemPath] ]
          .map(([principal, method, path]) => ({ principal, method, path }));
        check(JSON.stringify(proof.requests.slice(requestStart)) === JSON.stringify(expectedRequests), 'BOUNDARY_UNEXPECTED_REQUESTS');
        proof.targets.push({ datasetId: target.id, golden: target.golden, createdItemId: created.id,
          initialRevision: created.revision, winnerRevision: winner.revision, conflictStatus: 412,
          readerEditStatus: 403, beforeCount: before.body.length, afterCount: after.body.length,
          existingValuesSha256: itemsHash(after.body), unsavedEditsPreserved: true, archived: true });
        console.log(JSON.stringify({ status: 'DATASET_BOUNDARIES_PROVED', ...proof.targets.at(-1), checkedAt: msk() }));
      } finally { await stale.close(); }
    }
    check(proof.pageErrors === 0 && proof.modelLaunches === 0, 'BOUNDARY_BROWSER_DIAGNOSTICS');
    proof.status = 'PASS';
  } catch (error) {
    console.log(JSON.stringify({ status: 'BOUNDARY_FAILED', stage, failureCode:
      /^[A-Z][A-Z0-9_]+$/.test(error?.message ?? '') ? error.message : 'BROWSER_OPERATION_FAILED',
      scriptLine: Number(error?.stack?.match(/verify-dataset-boundaries-ui\.mjs:(\d+)/)?.[1] ?? 0),
      targets: proof.targets, membership: proof.membership, pendingItemIds: [...pendingItems.values()] }));
    throw new Error('DATASET_BOUNDARIES_FAILED');
  } finally {
    for (const [path, itemId] of pendingItems) {
      const current = await request(page, path);
      if (current.status === 200) {
        const result = await request(page, path, 'DELETE', undefined,
          { 'If-Match': '"push-dataset-item-' + current.body.revision + '"' });
        proof.cleanup.push({ itemId, status: result.status });
      }
    }
    if (granted) {
      const path = '/api/v1/admin/projects/' + projectId + '/memberships/' + granted.id;
      const revoked = await request(page, path, 'DELETE', { revision: granted.revision,
        reason: 'Dataset UI permission acceptance completed; restore the original no-membership state.' });
      check(revoked.status === 200 && revoked.body.membership.revokedAt !== null, 'BOUNDARY_MEMBERSHIP_RESTORE_FAILED');
      proof.membership.restored = true;
      await loginReader(true);
      check((await request(reader, api + '/datasets')).status === 404, 'BOUNDARY_REVOKED_ACCESS_REMAINS');
      console.log(JSON.stringify({ status: 'BOUNDARY_MEMBERSHIP_RESTORED', membershipId: granted.id, checkedAt: msk() }));
    }
    if (readerContext) await readerContext.close();
  }
  return { ...proof, completedAt: msk() };
}
