import type { components, paths } from '../types/openapi.generated'

export type ApiSchema<Name extends keyof components['schemas']> = components['schemas'][Name]
export type ApiEnvelope<Data = unknown> = Omit<ApiSchema<'ApiResponseObject'>, 'data'> & { data?: Data }

/** Springdoc leaves these fields optional; consumers may narrow them after validation. */
export type ApiResponseData<Path extends keyof paths, Method extends keyof paths[Path]> =
  paths[Path][Method] extends { responses: { 200: { content: infer Content } } }
    ? Content[keyof Content] extends { data?: infer Data } ? Data : never
    : never

export type ApiRequestBody<Path extends keyof paths> =
  paths[Path] extends { post: infer Operation }
    ? Operation extends { requestBody?: { content: { 'application/json': infer Body } } } ? Body : Record<string, never>
    : never

type ExpandParameters<Path extends string> = Path extends `${infer Prefix}{${string}}${infer Suffix}`
  ? `${Prefix}${string}${ExpandParameters<Suffix>}` : Path
type RuntimePath<Path extends string> = Path extends `/api${infer Rest}` ? ExpandParameters<Rest> : never

/** Keep the existing transport and inferred GET/POST behavior, but check REST paths and request keys. */
type GeneratedApiArguments = {
  [Path in keyof paths]: paths[Path] extends { post: unknown }
    ? [path: RuntimePath<Path>, body: ApiRequestBody<Path>]
    : paths[Path] extends { get: unknown } ? [path: RuntimePath<Path>] : never
}[keyof paths]

// Query strings extend the generated ranking route; request bodies remain generated.
export type ApiArguments = GeneratedApiArguments
  | [path: `/ranking?limit=${number}`]

export type IdleResult = Omit<Required<NonNullable<ApiResponseData<'/api/idle/settle', 'post'>>>, 'rewards'> & {
  rewards: Required<ApiSchema<'Rewards'>>
}
