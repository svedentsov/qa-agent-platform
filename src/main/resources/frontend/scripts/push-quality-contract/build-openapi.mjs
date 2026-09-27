import {sharedDefinitions} from './shared-definitions.mjs';
import {runs_rows} from './runs-rows.mjs';
import {profiles} from './profiles.mjs';
import {exports_metrics} from './exports-metrics.mjs';
import {evaluator_catalog} from './evaluator-catalog.mjs';
import {project_dictionaries} from './project-dictionaries.mjs';
import {audit_traces} from './audit-traces.mjs';

// Each resource module owns its base paths/schemas and any audit-specific
// overrides. Shared definitions retain the common contract shell and the
// unchanged dataset contract sections.
const resourceDefinitions = [
    runs_rows,
    profiles,
    exports_metrics,
    evaluator_catalog,
    project_dictionaries,
    audit_traces,
];

const clone = value => structuredClone(value);

const ordered = (values, order) => {
    const keys = Object.keys(values);
    const preferred = order.filter(key => Object.hasOwn(values, key));
    const selected = new Set(preferred);
    return Object.fromEntries([
        ...preferred,
        ...keys.filter(key => !selected.has(key)),
    ].map(key => [key, values[key]]));
};

const applyRemovals = (target, removals) => {
    for (const name of removals) delete target[name];
};

export const validateOpenApi = openApi => {
    const operationIds = new Set();
    const methods = new Set(['get', 'post', 'put', 'patch', 'delete', 'options', 'head', 'trace']);
    for (const [path, pathItem] of Object.entries(openApi.paths ?? {})) {
        for (const [method, operation] of Object.entries(pathItem ?? {})) {
            if (!methods.has(method.toLowerCase()) || !operation || typeof operation !== 'object') continue;
            if (typeof operation.operationId !== 'string' || operation.operationId.length === 0) {
                throw new Error(`Missing operationId for ${method.toUpperCase()} ${path}`);
            }
            if (operationIds.has(operation.operationId)) {
                throw new Error(`Duplicate operationId ${operation.operationId}`);
            }
            operationIds.add(operation.operationId);
        }
    }

    const visit = (value, location) => {
        if (Array.isArray(value)) {
            value.forEach((item, index) => visit(item, `${location}[${index}]`));
            return;
        }
        if (!value || typeof value !== 'object') return;
        if (typeof value.$ref === 'string' && value.$ref.startsWith('#/')) {
            const segments = value.$ref.slice(2).split('/').map(segment =>
                segment.replace(/~1/g, '/').replace(/~0/g, '~'),
            );
            const resolved = segments.reduce((current, segment) => current?.[segment], openApi);
            if (resolved === undefined) throw new Error(`Unresolved reference ${value.$ref} at ${location}`);
        }
        Object.entries(value).forEach(([key, nested]) => visit(nested, `${location}.${key}`));
    };
    visit(openApi, 'openapi');
    return {operationCount: operationIds.size};
};

const basePathsAndSchemas = () => {
    const paths = {...sharedDefinitions.base.paths};
    const schemas = {...sharedDefinitions.base.components.schemas};
    for (const definition of resourceDefinitions) {
        Object.assign(paths, definition.base.paths);
        Object.assign(schemas, definition.base.schemas);
    }
    return {paths, schemas};
};

export const buildPushQualityOpenApi = () => {
    const {paths, schemas} = basePathsAndSchemas();
    const openApi = {
        openapi: sharedDefinitions.base.openapi,
        info: clone(sharedDefinitions.base.info),
        security: clone(sharedDefinitions.base.security),
        tags: clone(sharedDefinitions.base.tags),
        paths: ordered(paths, sharedDefinitions.baseOrder.paths),
        components: {
            securitySchemes: ordered(
                clone(sharedDefinitions.base.components.securitySchemes),
                sharedDefinitions.baseOrder.securitySchemes,
            ),
            responses: ordered(
                clone(sharedDefinitions.base.components.responses),
                sharedDefinitions.baseOrder.responses,
            ),
            parameters: ordered(
                clone(sharedDefinitions.base.components.parameters),
                sharedDefinitions.baseOrder.parameters,
            ),
            schemas: ordered(schemas, sharedDefinitions.baseOrder.schemas),
        },
    };
    validateOpenApi(openApi);
    return openApi;
};

export const buildPushQualityAuditOpenApi = () => {
    const openApi = buildPushQualityOpenApi();
    const removals = sharedDefinitions.audit.removals;
    for (const name of removals.paths) delete openApi.paths[name];
    for (const name of removals.schemas) delete openApi.components.schemas[name];
    applyRemovals(openApi.components.responses, removals.responses);
    applyRemovals(openApi.components.parameters, removals.parameters);
    applyRemovals(openApi.components.securitySchemes, removals.securitySchemes);

    Object.assign(openApi.paths, sharedDefinitions.audit.paths);
    Object.assign(openApi.components.schemas, sharedDefinitions.audit.schemas);
    for (const definition of resourceDefinitions) {
        applyRemovals(openApi.paths, definition.removePaths);
        applyRemovals(openApi.components.schemas, definition.removeSchemas);
        Object.assign(openApi.paths, definition.audit.paths);
        Object.assign(openApi.components.schemas, definition.audit.schemas);
        for (const kind of ['responses', 'parameters', 'securitySchemes']) {
            Object.assign(openApi.components[kind], definition.audit[kind] ?? {});
        }
    }
    for (const kind of ['responses', 'parameters', 'securitySchemes']) {
        Object.assign(openApi.components[kind], sharedDefinitions.audit.components[kind]);
    }
    openApi.openapi = sharedDefinitions.audit.openapi;
    openApi.info = clone(sharedDefinitions.audit.info);
    openApi.security = clone(sharedDefinitions.audit.security);
    openApi.tags = clone(sharedDefinitions.audit.tags);
    openApi.paths = ordered(openApi.paths, sharedDefinitions.auditOrder.paths);
    for (const kind of ['schemas', 'securitySchemes', 'responses', 'parameters']) {
        openApi.components[kind] = ordered(openApi.components[kind], sharedDefinitions.auditOrder[kind]);
    }
    openApi.components = ordered(openApi.components, [
        'securitySchemes',
        'parameters',
        'responses',
        'schemas',
    ]);
    validateOpenApi(openApi);
    return openApi;
};

export const PUSH_QUALITY_PAGE_LIMITS = sharedDefinitions.pageLimits;

const quote = value => JSON.stringify(value);
const identifier = value => /^[A-Za-z_$][A-Za-z0-9_$]*$/.test(value)
    ? value
    : quote(value);

const schemaToTypeScript = schema => {
    if (!schema) return 'unknown';
    if (schema.nullable) {
        const {nullable: _ignored, ...nonNullable} = schema;
        return `${schemaToTypeScript(nonNullable)} | null`;
    }
    if (schema.$ref) return schema.$ref.split('/').at(-1);
    if (schema.oneOf) return schema.oneOf.map(schemaToTypeScript).join(' | ');
    if (schema.enum) return schema.enum.map(quote).join(' | ');
    if (schema.format === 'binary') return 'Blob';
    if (schema.type === 'string') return 'string';
    if (schema.type === 'integer' || schema.type === 'number') return 'number';
    if (schema.type === 'boolean') return 'boolean';
    if (schema.type === 'array') return `Array<${schemaToTypeScript(schema.items)}>`;
    if (schema.type === 'object' || schema.properties) {
        const required = new Set(schema.required ?? []);
        const fields = Object.entries(schema.properties ?? {}).map(([name, value]) =>
            `  ${identifier(name)}${required.has(name) ? '' : '?'}: ${schemaToTypeScript(value)};`,
        );
        if (schema.additionalProperties === true) fields.push('  [key: string]: unknown;');
        else if (schema.additionalProperties && typeof schema.additionalProperties === 'object') {
            fields.push(`  [key: string]: ${schemaToTypeScript(schema.additionalProperties)};`);
        }
        return fields.length ? `{\n${fields.join('\n')}\n}` : 'Record<string, unknown>';
    }
    return 'unknown';
};

const responseSchema = operation => {
    const success = Object.entries(operation.responses).find(([status]) => /^2\d\d$/.test(status));
    return Object.values(success?.[1]?.content ?? {})[0]?.schema ?? null;
};
const requestSchema = operation => Object.values(operation.requestBody?.content ?? {})[0]?.schema ?? null;
const parameterObjectType = (parameters, location) => {
    const selected = (parameters ?? []).filter(parameter => parameter.in === location);
    if (!selected.length) return null;
    const fields = selected.map(parameter =>
        `    ${identifier(parameter.name)}${parameter.required ? '' : '?'}: ${schemaToTypeScript(parameter.schema)};`,
    );
    return `{\n${fields.join('\n')}\n  }`;
};
const operationRequestType = operation => {
    const fields = [];
    for (const location of ['path', 'query', 'header']) {
        const type = parameterObjectType(operation.parameters, location);
        if (!type) continue;
        const property = location === 'header' ? 'headers' : location;
        const hasRequired = operation.parameters.some(parameter => parameter.in === location && parameter.required);
        fields.push(`  ${property}${hasRequired ? '' : '?'}: ${type};`);
    }
    const body = requestSchema(operation);
    if (body) fields.push(`  body${operation.requestBody.required ? '' : '?'}: ${schemaToTypeScript(body)};`);
    return fields.length ? `{\n${fields.join('\n')}\n}` : 'Record<never, never>';
};

export const generatePushQualityTypeScript = openApi => {
    const operationEntries = [];
    for (const [path, pathItem] of Object.entries(openApi.paths)) {
        for (const method of ['get', 'post', 'put', 'patch', 'delete']) {
            const operation = pathItem[method];
            if (!operation) continue;
            const success = Object.entries(operation.responses).find(([status]) => /^2\d\d$/.test(status));
            operationEntries.push({
                operationId: operation.operationId,
                method: method.toUpperCase(),
                path,
                requestMediaType: Object.keys(operation.requestBody?.content ?? {})[0] ?? null,
                responseMediaType: success ? Object.keys(success[1].content ?? {})[0] ?? null : null,
                parameters: operation.parameters ?? [],
                requestBody: operation.requestBody,
                responses: operation.responses,
            });
        }
    }
    const pageLimits = PUSH_QUALITY_PAGE_LIMITS;
    const schemaTypes = Object.entries(openApi.components.schemas)
        .map(([name, schema]) => `export type ${name} = ${schemaToTypeScript(schema)};`)
        .join('\n\n');
    const operationMetadata = operationEntries.map(operation =>
        `  ${operation.operationId}: { method: ${quote(operation.method)}, path: ${quote(operation.path)}, requestMediaType: ${quote(operation.requestMediaType)}, responseMediaType: ${quote(operation.responseMediaType)} },`,
    ).join('\n');
    const requestMap = operationEntries.map(operation => `  ${operation.operationId}: ${operationRequestType(operation)};`).join('\n');
    const responseMap = operationEntries.map(operation => `  ${operation.operationId}: ${schemaToTypeScript(responseSchema(operation))};`).join('\n');
    return `// Generated by scripts/generate-push-quality-api-contract.mjs. Do not edit.\n`
        + `export const PUSH_QUALITY_API_PREFIX = "/api/v1" as const;\n`
        + `export const PUSH_QUALITY_API_VERSION = ${quote(openApi.info.version)} as const;\n\n`
        + `export const PUSH_QUALITY_PAGE_LIMITS = ${JSON.stringify(pageLimits, null, 2)} as const;\n\n`
        + `${schemaTypes}\n\nexport const PUSH_QUALITY_OPERATIONS = {\n${operationMetadata}\n} as const;\n\n`
        + `export type PushQualityOperationId = keyof typeof PUSH_QUALITY_OPERATIONS;\n\n`
        + `export type PushQualityRequestByOperation = {\n${requestMap}\n};\n\n`
        + `export type PushQualityResponseByOperation = {\n${responseMap}\n};\n\n`
        + `export type PushQualityTransportRequest = {\n  operationId: PushQualityOperationId;\n  method: string;\n  path: string;\n  query?: Record<string, unknown>;\n  headers?: Record<string, unknown>;\n  body?: unknown;\n  requestMediaType: string | null;\n  responseMediaType: string | null;\n};\n\n`
        + `export type PushQualityTransport = <TResponse>(\n`
        + `  request: PushQualityTransportRequest,\n`
        + `) => Promise<TResponse>;\n\n`
        + `export const pushQualityOperationPath = (\n`
        + `  operationId: PushQualityOperationId,\n`
        + `  pathParameters: Record<string, string | number> = {},\n`
        + `): string => {\n`
        + `  const template = PUSH_QUALITY_OPERATIONS[operationId].path;\n`
        + `  return template.replace(/\\{([^}]+)\\}/g, (_match, name: string) => {\n`
        + `    const value = pathParameters[name];\n`
        + `    if (value === undefined || value === null || value === '') {\n`
        + `      throw new Error(\`Missing path parameter \${name} for \${operationId}\`);\n`
        + `    }\n`
        + `    return encodeURIComponent(String(value));\n`
        + `  });\n`
        + `};\n\n`
        + `export const pushQualityOperationEndpoint = (\n`
        + `  operationId: PushQualityOperationId,\n`
        + `  pathParameters: Record<string, string | number> = {},\n`
        + `): string => pushQualityOperationPath(operationId, pathParameters)\n`
        + `  .slice(PUSH_QUALITY_API_PREFIX.length);\n\n`
        + `export const createPushQualityContractClient = (\n`
        + `  transport: PushQualityTransport,\n`
        + `) => ({\n`
        + `  request: <TOperation extends PushQualityOperationId>(\n`
        + `    operationId: TOperation,\n`
        + `    request: PushQualityRequestByOperation[TOperation],\n`
        + `  ): Promise<PushQualityResponseByOperation[TOperation]> => {\n`
        + `    const operation = PUSH_QUALITY_OPERATIONS[operationId];\n`
        + `    const input = request as {\n`
        + `      path?: Record<string, string | number>;\n`
        + `      query?: Record<string, unknown>;\n`
        + `      headers?: Record<string, unknown>;\n`
        + `      body?: unknown;\n`
        + `    };\n`
        + `    return transport<PushQualityResponseByOperation[TOperation]>({\n`
        + `      operationId,\n`
        + `      method: operation.method,\n`
        + `      path: pushQualityOperationPath(operationId, input.path),\n`
        + `      query: input.query,\n`
        + `      headers: input.headers,\n`
        + `      body: input.body,\n`
        + `      requestMediaType: operation.requestMediaType,\n`
        + `      responseMediaType: operation.responseMediaType,\n`
        + `    });\n`
        + `  },\n`
        + `});\n`;
};
