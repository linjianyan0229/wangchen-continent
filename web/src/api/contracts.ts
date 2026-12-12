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

type Query<Path extends string> = Path | `${Path}?${string}`

/** One path may support multiple HTTP methods (e.g. browsing and listing goods). */
export type ApiArguments = {
  [P in keyof paths]:
    | (paths[P] extends { get: unknown } ? [path: Query<RuntimePath<P>>] : never)
    | (paths[P] extends { post: unknown } ? [path: RuntimePath<P>, body: ApiRequestBody<P>] : never)
    | (paths[P] extends { put: { requestBody: { content: { 'application/json': infer Body } } } }
      ? [path: RuntimePath<P>, body: Body, method: 'PUT'] : never)
    | (paths[P] extends { delete: unknown } ? [path: RuntimePath<P>, body: undefined, method: 'DELETE'] : never)
}[keyof paths]

export type IdleResult = Omit<Required<NonNullable<ApiResponseData<'/api/idle/settle', 'post'>>>, 'rewards'> & {
  rewards: Required<ApiSchema<'Rewards'>>
}
