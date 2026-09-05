import {readFile, writeFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
import {
  buildPushQualityOpenApi,
  generatePushQualityTypeScript,
  validateOpenApi,
} from './push-quality-contract/build-openapi.mjs';

const OPENAPI_PATH = new URL('../../openapi/push-quality-v1.json', import.meta.url);
const TYPESCRIPT_PATH = new URL('../src/features/push-quality/pushQualityApiContract.generated.ts', import.meta.url);
const CHECK_ONLY = process.argv.includes('--check');

export const buildPushQualityApiContract = () => {
  const openApi = buildPushQualityOpenApi();
  const {operationCount} = validateOpenApi(openApi);
  if (operationCount !== 94) throw new Error('Push Quality contract must contain exactly 94 unique operations');
  return {
    openApi,
    operationCount,
    typescriptText: generatePushQualityTypeScript(openApi),
  };
};

const verifyOrWrite = async (path, expected, label) => {
  if (!CHECK_ONLY) {
    await writeFile(path, expected, 'utf8');
    return;
  }
  let actual;
  try {
    actual = await readFile(path, 'utf8');
  } catch {
    throw new Error(`${label} is missing; run npm run generate:push-quality-api`);
  }
  const normalizeLineEndings = value => value.replace(/\r\n?/g, '\n');
  if (normalizeLineEndings(actual) !== normalizeLineEndings(expected)) {
    throw new Error(`${label} is stale; run npm run generate:push-quality-api`);
  }
};

const main = async () => {
  const {openApi, operationCount, typescriptText} = buildPushQualityApiContract();
  const openApiText = `${JSON.stringify(openApi, null, 2)}\n`;
  await verifyOrWrite(OPENAPI_PATH, openApiText, 'Push Quality OpenAPI');
  await verifyOrWrite(TYPESCRIPT_PATH, typescriptText, 'Push Quality TypeScript contract');
  process.stdout.write(`${CHECK_ONLY ? 'Verified' : 'Generated'} Push Quality API contract: ${operationCount} operations, version ${openApi.info.version}.\n`);
};

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) await main();
